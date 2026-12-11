package com.astrlocal.ai.core

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/** A model that lives on another machine: a cloud provider, or a phone/PC on the LAN. */
data class RemoteEndpoint(
    val id: String,
    val name: String,
    val baseUrl: String,        // stored WITHOUT trailing slash, e.g. "https://api.openai.com/v1"
    val apiKey: String = "",
    val model: String = "local",
    val source: String = "cloud",   // "cloud" | "lan" | "pair"
    val addedAt: Long = System.currentTimeMillis()
) {
    /** One list row title: name plus host; falls back to the host when the name is blank. */
    val display: String get() = if (name.isBlank()) hostLabel else "$name · $hostLabel"

    val isLan: Boolean get() = source != "cloud"

    /** Host with port, no scheme and no path — "api.openai.com" or "192.168.1.5:8100". */
    val hostLabel: String
        get() {
            val raw = baseUrl.trim()
            val afterScheme = if (raw.contains("://")) raw.substringAfter("://") else raw
            val host = afterScheme.substringBefore('/').substringBefore('?')
            return host.ifBlank { raw }
        }

    companion object {
        /**
         * 规整用户输入的地址：去空白、去结尾斜杠；只有"主机后面没有路径段"时才补 /v1，
         * 这样 "https://x/v1" 原样保留，"http://192.168.1.5:8100" 变成 ".../v1"。
         */
        fun sanitizeBase(url: String): String {
            val t = url.trim().trimEnd('/')
            if (t.isEmpty()) return t
            val schemeAt = t.indexOf("://")
            // 从 scheme 之后开始找第一个 '/'：找不到就说明只有主机，没有路径段
            val pathAt = if (schemeAt >= 0) t.indexOf('/', schemeAt + 3) else t.indexOf('/')
            return if (pathAt < 0) "$t/v1" else t
        }

        /**
         * 稳定 id。先 sanitizeBase 再取哈希，所以 "http://x" 和 "http://x/" 落到同一个 id，
         * 同一台机器反复添加不会长出多条记录。
         */
        fun guessId(baseUrl: String): String =
            "remote-" + Integer.toHexString(sanitizeBase(baseUrl).hashCode()).take(8)
    }
}

/**
 * 远端端点清单。整份列表写成一个小 json（filesDir/remotes.json），
 * 每次改动整文件重写 —— 文件只有几百字节，不值得做增量落盘。
 */
class RemoteStore(context: Context) {

    private val file = File(context.filesDir, "remotes.json")

    private val _endpoints = MutableStateFlow<List<RemoteEndpoint>>(emptyList())
    val endpoints: StateFlow<List<RemoteEndpoint>> = _endpoints.asStateFlow()

    /** 在线状态只活在内存里：它是一次探测的结论，重启后重新探测即可。 */
    private val online = mutableMapOf<String, Boolean>()

    init {
        load()
    }

    fun upsert(ep: RemoteEndpoint) {
        val cur = _endpoints.value
        // 命中同 id 就原位替换（保持列表顺序），否则追加到末尾
        _endpoints.value = if (cur.any { it.id == ep.id }) {
            cur.map { if (it.id == ep.id) ep else it }
        } else {
            cur + ep
        }
        persist()
    }

    fun remove(id: String) {
        online.remove(id)
        _endpoints.value = _endpoints.value.filterNot { it.id == id }
        persist()
    }

    fun find(id: String): RemoteEndpoint? = _endpoints.value.firstOrNull { it.id == id }

    fun setOnline(id: String, online: Boolean) {
        this.online[id] = online
    }

    /** null = 还没探测过（UI 显示灰点，而不是"离线"）。 */
    fun onlineOf(id: String): Boolean? = online[id]

    // ------------------------------------------------------------------ persist

    private fun load() {
        if (!file.exists()) return
        val list = runCatching {
            val arr = JSONObject(file.readText()).optJSONArray("endpoints") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val base = o.optString("baseUrl").trimEnd('/')
                    if (base.isBlank()) continue
                    val id = o.optString("id").ifBlank { RemoteEndpoint.guessId(base) }
                    add(
                        RemoteEndpoint(
                            id = id,
                            name = o.optString("name").ifBlank { id },
                            baseUrl = base,
                            apiKey = o.optString("apiKey", ""),
                            model = o.optString("model", "local").ifBlank { "local" },
                            source = o.optString("source", "cloud").ifBlank { "cloud" },
                            addedAt = o.optLong("addedAt", 0L)
                        )
                    )
                }
            }
        }.getOrElse { emptyList() }
        _endpoints.value = list
    }

    private fun persist() {
        runCatching {
            val arr = JSONArray()
            _endpoints.value.forEach { e ->
                arr.put(
                    JSONObject()
                        .put("id", e.id)
                        .put("name", e.name)
                        .put("baseUrl", e.baseUrl)
                        .put("apiKey", e.apiKey)
                        .put("model", e.model)
                        .put("source", e.source)
                        .put("addedAt", e.addedAt)
                )
            }
            file.writeText(JSONObject().put("endpoints", arr).toString())
        }
    }
}

/**
 * OpenAI 兼容的远端调用。三条路径的失败姿势不同：probe 只回 true/false，
 * models 失败回空表，只有 chat 把错误抛出来交给 UI 显示。
 */
class RemoteClient(private val http: OkHttpClient = DEFAULT) {

    /** 探测专用：总时长 8 秒封顶，局域网里连不上的机器不该让界面干等。 */
    private val probeHttp: OkHttpClient by lazy {
        http.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()
    }

    /** 列模型也压一个上限，避免半死的服务把协程一直挂住。 */
    private val listHttp: OkHttpClient by lazy {
        http.newBuilder().callTimeout(20, TimeUnit.SECONDS).build()
    }

    suspend fun probe(ep: RemoteEndpoint): Boolean = withContext(Dispatchers.IO) {
        try {
            probeHttp.newCall(get(ep, "/models")).execute().use { it.isSuccessful }
        } catch (c: CancellationException) {
            throw c            // 取消必须透传，否则调用方就中断不了
        } catch (t: Throwable) {
            false
        }
    }

    suspend fun models(ep: RemoteEndpoint): List<String> = withContext(Dispatchers.IO) {
        try {
            listHttp.newCall(get(ep, "/models")).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList<String>()
                val body = resp.body?.string().orEmpty()
                // 2xx 但没有 data 数组（有的服务回 html 或空对象）→ 当作没有模型，不报错
                val data = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull()
                    ?: return@use emptyList<String>()
                buildList {
                    for (i in 0 until data.length()) {
                        val id = data.optJSONObject(i)?.optString("id").orEmpty()
                        if (id.isNotBlank()) add(id)
                    }
                }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            emptyList()
        }
    }

    suspend fun chat(
        ep: RemoteEndpoint,
        systemPrompt: String,
        messages: List<Pair<String, String>>,   // role to content, oldest first
        temperature: Float,
        maxTokens: Int,
        onToken: (String) -> Unit,
        imageDataUrl: String? = null            // 给了就按 OpenAI 的 image_url 多模态格式发
    ): String = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("model", ep.model)
            .put(
                "messages",
                JSONArray().apply {
                    put(JSONObject().put("role", "system").put("content", systemPrompt))
                    messages.forEachIndexed { i, (role, content) ->
                        val last = i == messages.lastIndex
                        if (last && imageDataUrl != null && role == "user") {
                            // 图文混排：一段文字 + 一张图
                            put(
                                JSONObject().put("role", role).put(
                                    "content",
                                    JSONArray()
                                        .put(JSONObject().put("type", "text").put("text", content))
                                        .put(
                                            JSONObject()
                                                .put("type", "image_url")
                                                .put("image_url", JSONObject().put("url", imageDataUrl))
                                        )
                                )
                            )
                        } else {
                            put(JSONObject().put("role", role).put("content", content))
                        }
                    }
                }
            )
            .put("temperature", temperature.toDouble())
            .put("max_tokens", maxTokens)
            .put("stream", true)

        http.newCall(post(ep, "/chat/completions", payload.toString())).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}: ${errorSnippet(resp)}")
            }
            val source = resp.body?.source()
                ?: throw IllegalStateException("HTTP ${resp.code}: empty body")
            val out = StringBuilder()

            while (true) {
                // socket 读是阻塞的，一行检查一次取消信号是这里唯一能做到的"可中断"
                ensureActive()
                val line = source.readUtf8Line() ?: break
                val text = line.trim()
                if (text.isEmpty()) continue

                // 不认 stream 参数的服务会直接把整个 chat.completion 对象糊回来（可能就一行）
                if (text.startsWith("{")) {
                    val whole = extract(text)
                    if (whole.isNotEmpty()) {
                        out.append(whole)
                        onToken(whole)
                    }
                    continue
                }

                if (!text.startsWith("data:")) continue   // event:/id:/注释行一律忽略
                val data = text.removePrefix("data:").trim()
                if (data.isEmpty()) continue
                if (data == "[DONE]") break               // 流结束，后面不会再有正文
                val piece = extract(data)
                if (piece.isEmpty()) continue
                out.append(piece)
                onToken(piece)
            }
            out.toString()
        }
    }

    // ------------------------------------------------------------------- helpers

    private fun baseOf(ep: RemoteEndpoint): String = ep.baseUrl.trim().trimEnd('/')

    /** 没填 key 就不发 Authorization，免得本地服务把 "Bearer " 当成错误凭证。 */
    private fun Request.Builder.auth(ep: RemoteEndpoint): Request.Builder =
        if (ep.apiKey.isBlank()) this else header("Authorization", "Bearer ${ep.apiKey}")

    private fun get(ep: RemoteEndpoint, path: String): Request =
        Request.Builder().url(baseOf(ep) + path).auth(ep).get().build()

    private fun post(ep: RemoteEndpoint, path: String, body: String): Request =
        Request.Builder().url(baseOf(ep) + path).auth(ep)
            .post(body.toRequestBody(JSON_MEDIA))
            .build()

    /** 一帧里取正文：先 delta.content（流式），取不到再退到 message.content（整包）。 */
    private fun extract(json: String): String {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return ""
        val choice = root.optJSONArray("choices")?.optJSONObject(0) ?: return ""
        val delta = choice.optJSONObject("delta")?.optString("content").orEmpty()
        if (delta.isNotEmpty()) return delta
        return choice.optJSONObject("message")?.optString("content").orEmpty()
    }

    /** 错误响应最多留 300 字，别把整页 html 塞进异常消息。 */
    private fun errorSnippet(resp: Response): String {
        val src = runCatching { resp.body?.source() }.getOrNull() ?: return ""
        // peek 先试着读满 300 字节；响应更短会抛 EOF，那时再整段读一次（peek 没消费源）
        val text = runCatching { src.peek().readUtf8(300L) }
            .getOrElse { runCatching { src.readUtf8() }.getOrNull().orEmpty() }
        return text.replace('\n', ' ').replace('\r', ' ').replace('\t', ' ').trim().take(300)
    }

    companion object {
        /**
         * 默认客户端：连接 20 s；读不设超时 —— 流式生成两帧之间可能长时间静默，
         * 读超时会把正常的长回答掐断。总时长也不封顶（生成可能有几分钟）。
         */
        val DEFAULT: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.SECONDS)
            .build()

        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
    }
}