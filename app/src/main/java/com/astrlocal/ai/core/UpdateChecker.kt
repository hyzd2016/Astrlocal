package com.astrlocal.ai.core

import androidx.core.content.pm.PackageInfoCompat
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import androidx.core.net.toUri

/** 远程 version.json 里的版本信息（与 chat_app 的格式对齐）。 */
data class UpdateInfo(
    val version: String = "",
    val versionCode: Int = 0,
    val downloadUrl: String = "",
    val downloadUrls: List<String> = emptyList(),
    val releaseNotes: String = "",
    val forceUpdate: Boolean = false
)

/**
 * 应用更新：启动时后台静默检查 version.json，有新版本就弹更新窗；
 * 用户点「立即更新」后下载 APK 并调起系统安装（应用内更新）。
 *
 * 对齐 chat_app 的 update_service.dart / update_dialog.dart：
 * 同一份 JSON 格式 version / versionCode / downloadUrl / releaseNotes / forceUpdate。
 */
class UpdateChecker(context: Context) {

    private val app = context.applicationContext
    private val _available = MutableStateFlow<UpdateInfo?>(null)
    val available: StateFlow<UpdateInfo?> = _available.asStateFlow()
    private val _progress = MutableStateFlow<Float?>(null)
    /** 下载进度 0..1；null 表示当前没在下载。 */
    val progress: StateFlow<Float?> = _progress.asStateFlow()
    private val _downloading = MutableStateFlow(false)
    val downloading: StateFlow<Boolean> = _downloading.asStateFlow()
    private val _message = MutableStateFlow("")
    val message: StateFlow<String> = _message.asStateFlow()

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder().addInterceptor(CleartextPolicy.interceptor)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    val currentVersionCode: Int
        get() = runCatching {
            // longVersionCode 是 API 28+；PackageInfoCompat 在旧系统退回 versionCode
            val info = app.packageManager.getPackageInfo(app.packageName, 0)
            PackageInfoCompat.getLongVersionCode(info).toInt()
        }.getOrDefault(0)

    val currentVersionName: String
        get() = runCatching {
            app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
        }.getOrDefault("")

    /** 检查更新：按顺序尝试多个地址，有新版本就写入 [available] 并返回。 */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        for (url in CHECK_URLS) {
            val info = runCatching {
                val request = Request.Builder()
                    .url(url)
                    .header("Cache-Control", "no-cache")
                    .header("User-Agent", "AstrLocal/${currentVersionName}")
                    .build()
                http.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val obj = JSONObject(resp.body.string().orEmpty())
                    val single = obj.optString("downloadUrl").orEmpty()
                    val list = obj.optJSONArray("downloadUrls")
                    val urls = ArrayList<String>()
                    if (list != null) {
                        for (i in 0 until list.length()) {
                            val u = list.optString(i).orEmpty()
                            if (u.isNotBlank()) urls.add(u)
                        }
                    }
                    if (urls.isEmpty() && single.isNotBlank()) urls.add(single)
                    UpdateInfo(
                        version = obj.optString("version"),
                        versionCode = obj.optInt("versionCode", 0),
                        downloadUrl = single,
                        downloadUrls = urls,
                        releaseNotes = obj.optString("releaseNotes"),
                        forceUpdate = obj.optBoolean("forceUpdate", false)
                    )
                }
            }.getOrNull()
            if (info != null && info.versionCode > currentVersionCode && info.downloadUrls.isNotEmpty()) {
                _available.value = info
                return@withContext info
            }
        }
        null
    }

    /** 下载 APK 到 cacheDir；成功返回文件，失败返回 null（原因写进 [message]）。 */
    suspend fun download(info: UpdateInfo): File? = withContext(Dispatchers.IO) {
        _downloading.value = true
        _message.value = "正在准备下载…"
        _progress.value = 0f
        var result: File? = null
        for ([index, url] in info.downloadUrls.withIndex()) {
            val name = if (info.version.isNotBlank()) "AstrLocal-${info.version}.apk" else "update.apk"
            val file = File(app.cacheDir, name)
            val ok = runCatching {
                if (file.exists()) file.delete()
                val request = Request.Builder().url(url).build()
                http.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val body = resp.body
                    val total = body.contentLength()
                    body.byteStream().use { input ->
                        file.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var received = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                received += n
                                if (total > 0) {
                                    _progress.value = (received.toFloat() / total).coerceIn(0f, 1f)
                                }
                            }
                        }
                    }
                    if (file.length() < 1024) error("下载的文件不完整")
                    file
                }
            }.getOrNull()
            if (ok != null) {
                result = ok
                _progress.value = 1f
                _message.value = "下载完成"
                break
            }
            if (index < info.downloadUrls.lastIndex) {
                _message.value = "下载失败，正在换一个镜像…"
                _progress.value = 0f
            }
        }
        if (result == null) {
            _message.value = "下载失败，请检查网络后重试"
            _progress.value = null
        }
        _downloading.value = false
        result
    }

    /** 是否可以安装未知来源应用（Android 8+ 需要用户授权）。 */
    fun canInstall(): Boolean = runCatching {
        app.packageManager.canRequestPackageInstalls()
    }.getOrDefault(true)

    /** 跳到「安装未知应用」授权页。 */
    fun openInstallPermission() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                "package:${app.packageName}".toUri()
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            app.startActivity(intent)
        }
    }

    /** 调起系统安装器安装已下载的 APK。 */
    fun install(file: File): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        app.startActivity(intent)
        true
    }.getOrDefault(false)

    /** 关闭更新弹窗（强制更新时不允许关）。 */
    fun dismiss() {
        if (_available.value?.forceUpdate == true) return
        _available.value = null
        _progress.value = null
        _message.value = ""
    }

    companion object {
        /** 更新清单地址：香港服务器优先，GitHub raw 作备用。 */
        val CHECK_URLS = listOf(
            "https://astrlocal.zly.l.cd/app-version.json",
            "https://raw.githubusercontent.com/hyzd2016/Astrlocal/main/app/version.json"
        )
    }
}
