package com.astrlocal.ai.core

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

/**
 * Cloudflare Tunnel, driven by the `cloudflared` binary that ships inside the APK
 * (`jniLibs/arm64-v8a/libcloudflared.so`, executable only from nativeLibraryDir on modern
 * Android because of W^X).
 *
 * Two modes:
 *  - [Mode.QUICK]  no account at all, Cloudflare hands back a random `*.trycloudflare.com` URL
 *  - [Mode.TOKEN]  the user pastes a tunnel token from Zero Trust; the hostname is theirs and
 *                  is shown from [TunnelState.host]
 *
 * Both point at `http://127.0.0.1:<serverPort>`, i.e. the port is forwarded for the user —
 * they never have to touch a router.
 */
class TunnelManager(
    private val context: Context,
    private val settings: SettingsStore
) {

    enum class Mode { OFF, QUICK, TOKEN }

    data class TunnelState(
        val mode: Mode = Mode.OFF,
        val running: Boolean = false,
        val starting: Boolean = false,
        val url: String = "",
        val host: String = "",
        val message: String = "未启动",
        val lines: List<String> = emptyList()
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var process: Process? = null
    private var pump: Job? = null

    private val _state = MutableStateFlow(TunnelState())
    val state: StateFlow<TunnelState> = _state.asStateFlow()

    /** The packaged binary, if this build actually carries one. */
    val binary: File?
        get() = runCatching {
            File(context.applicationInfo.nativeLibraryDir, "libcloudflared.so").takeIf { it.isFile }
        }.getOrNull()

    val supported: Boolean get() = binary != null

    private fun targetUrl(): String = "http://127.0.0.1:${settings.value.serverPort}"

    fun startQuick() {
        if (_state.value.starting || _state.value.running) return
        val bin = binary ?: run {
            _state.value = _state.value.copy(message = "这个安装包没有内置 cloudflared")
            return
        }
        spawn(
            bin = bin,
            mode = Mode.QUICK,
            host = "",
            args = listOf(
                bin.absolutePath, "tunnel", "--no-autoupdate",
                "--url", targetUrl()
            )
        )
    }

    fun startToken(token: String, host: String) {
        if (_state.value.starting || _state.value.running) return
        if (token.isBlank()) {
            _state.value = _state.value.copy(message = "tunnel token 不能为空")
            return
        }
        val bin = binary ?: run {
            _state.value = _state.value.copy(message = "这个安装包没有内置 cloudflared")
            return
        }
        spawn(
            bin = bin,
            mode = Mode.TOKEN,
            host = host.trim(),
            args = listOf(
                bin.absolutePath, "tunnel", "--no-autoupdate", "run", "--token", token.trim()
            )
        )
    }

    private fun spawn(bin: File, mode: Mode, host: String, args: List<String>) {
        stop(quiet = true)
        _state.value = TunnelState(
            mode = mode,
            starting = true,
            host = host,
            message = "正在启动 cloudflared…"
        )
        pump = scope.launch {
            try {
                // Since Android 10 binaries can only be executed from the native lib dir, and
                // PackageManager may hand them 644 — flip the exec bit before we fork.
                if (!bin.canExecute()) bin.setExecutable(true, false)
                val builder = ProcessBuilder(args).redirectErrorStream(true)
                builder.directory(context.filesDir)
                // Go's TLS stack looks for a CA bundle on Linux paths that don't exist on
                // Android, so hand it the one we ship in assets.
                caBundle()?.let { builder.environment()["SSL_CERT_FILE"] = it.absolutePath }
                builder.environment()["HOME"] = context.filesDir.absolutePath
                builder.environment()["TMPDIR"] = context.cacheDir.absolutePath
                val proc = builder.start()
                process = proc
                val reader = BufferedReader(InputStreamReader(proc.inputStream))
                val collected = ArrayDeque<String>()
                var announced = false
                while (isActive) {
                    val line = reader.readLine() ?: break
                    collected.addLast(line)
                    while (collected.size > 60) collected.removeFirst()

                    val found = urlIn(line)
                    val updates = mutableMapOf<String, Any>()
                    if (found != null && _state.value.url.isEmpty()) {
                        updates["url"] = found
                    }
                    if (line.contains("Registered tunnel connection", true) ||
                        line.contains("Connection registered", true)
                    ) {
                        announced = true
                    }
                    _state.value = _state.value.copy(
                        running = true,
                        starting = false,
                        url = (updates["url"] as? String) ?: _state.value.url,
                        message = when {
                            announced -> "隧道已注册"
                            _state.value.url.isNotBlank() -> "隧道已就绪"
                            else -> "正在连接 Cloudflare…"
                        },
                        lines = collected.toList()
                    )
                }
                val code = runCatching { proc.waitFor() }.getOrDefault(-1)
                _state.value = _state.value.copy(
                    running = false,
                    starting = false,
                    message = if (code == 0) "隧道已退出" else "隧道结束（退出码 $code）"
                )
            } catch (t: Throwable) {
                _state.value = _state.value.copy(
                    running = false,
                    starting = false,
                    message = "启动失败：${t.message ?: t.javaClass.simpleName}"
                )
            } finally {
                process = null
            }
        }
    }

    fun stop(quiet: Boolean = false) {
        pump?.cancel()
        pump = null
        runCatching { process?.destroy() }
        process = null
        if (!quiet) _state.value = TunnelState(message = "已停止")
    }

    private fun urlIn(line: String): String? =
        Regex("https://[a-z0-9][a-z0-9-]*\\.trycloudflare\\.com").find(line)?.value

    /** Copies assets/cacert.pem next to the app so cloudflared can verify TLS. */
    private fun caBundle(): File? = runCatching {
        val out = File(context.filesDir, "ssl/cacert.pem")
        if (!out.isFile || out.length() < 1024) {
            out.parentFile?.mkdirs()
            context.assets.open("cacert.pem").use { input ->
                out.outputStream().use { input.copyTo(it) }
            }
        }
        out.takeIf { it.isFile && it.length() > 1024 }
    }.getOrNull()
}