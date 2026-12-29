package com.astrlocal.ai.core.net

import com.astrlocal.ai.core.CleartextPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** 一次 HTTP 调用的结果。body 已按上限截断，truncated 标记是否截过。 */
data class HttpResult(
    val ok: Boolean,
    val status: Int,
    val url: String,
    val contentType: String,
    val body: String,
    val truncated: Boolean = false,
    val ms: Long = 0L,
    val error: String = ""
) {
    /** 给提示词/消息用的一行摘要：`HTTP 200 · 320ms · application/json` */
    val summary: String
        get() = if (status <= 0) error.ifBlank { "请求失败" }
        else "HTTP $status · ${ms}ms · ${contentType.ifBlank { "未知类型" }}"
}

/**
 * 通用 HTTP 调用（机器人「网络调用」的地基）。
 *
 * 这里只做一件事：把「方法 / 地址 / 头 / 请求体」发出去，把响应体按上限读回来，
 * 并且**任何异常都不往外抛**——网络层的错都变成 [HttpResult.error]，
 * 免得一个超时把整条回复链路打断。
 *
 * 刻意没有做「任意协议」：只放行 http / https，且挡掉内网地址（见 [isBlockedHost]），
 * 因为触发方是模型或远端用户，不能让它去探本机和局域网。
 */
object HttpApi {

    const val UA = "AstrLocal/2.2 (Android; bot)"

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder().addInterceptor(CleartextPolicy.interceptor)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .build()
    }

    /** 主机名黑名单：本机、局域网、链路本地、云元数据地址。 */
    private val blockedHosts = setOf(
        "localhost", "127.0.0.1", "0.0.0.0", "::1", "metadata.google.internal",
        "169.254.169.254", "100.100.100.200"   // 阿里云 / 腾讯云元数据
    )

    fun isBlockedHost(host: String): Boolean {
        val h = host.trim().lowercase().removeSurrounding("[", "]")
        if (h.isEmpty()) return true
        if (h in blockedHosts) return true
        if (h.endsWith(".local") || h.endsWith(".internal")) return true
        // IPv4 私有段 / 回环 / 链路本地
        val v4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$").find(h)
        if (v4 != null) {
            val a = v4.groupValues[1].toIntOrNull() ?: return true
            val b = v4.groupValues[2].toIntOrNull() ?: return true
            return when {
                a == 10 || a == 127 || a == 0 -> true
                a == 192 && b == 168 -> true
                a == 172 && b in 16..31 -> true
                a == 169 && b == 254 -> true
                a == 100 && b in 64..127 -> true      // CGNAT
                else -> false
            }
        }
        // IPv6 里只挡 ::1 / fe80:: / fd..（fc00::/7）
        if (h.contains(':')) {
            return h == "::1" || h.startsWith("fe80") || h.startsWith("fd") || h.startsWith("fc")
        }
        return false
    }

    /** 把用户写的地址补成完整 URL；不是 http(s) 的返回 null。 */
    fun normalizeUrl(raw: String): String? {
        var u = raw.trim().trim('<', '>', '"', '\'', '(', ')', '（', '）', '[', ']', '【', '】', '，', '。', '、')
        if (u.isEmpty()) return null
        if (!u.startsWith("http://", true) && !u.startsWith("https://", true)) {
            if (!u.contains('.')) return null
            u = "https://$u"
        }
        val host = runCatching { java.net.URI(u).host }.getOrNull() ?: return null
        if (isBlockedHost(host)) return null
        return u
    }

    /** 从一段文字里挑出所有链接（去掉中英文标点尾巴）。 */
    fun extractUrls(text: String, limit: Int = 4): List<String> {
        val found = Regex("""https?://[^\s<>"'（）()【】「」『』，。；、！？]+""")
            .findAll(text)
            .map { it.value.trimEnd('.', ',', ';', ':', ')', ']', '}', '。', '，', '、', '；', '！', '？', '"', '\'') }
            .filter { it.length > 8 }
            .distinct()
            .toList()
        return if (limit > 0) found.take(limit) else found
    }

    /**
     * 发一个请求。
     *
     * @param method GET / POST / PUT / DELETE / HEAD（大小写不敏感）
     * @param headers 额外请求头，`Key: Value` 的 Map
     * @param body 请求体（POST/PUT 用），为空则发空体
     * @param maxBytes 响应体读取上限，超出截断
     */
    suspend fun call(
        url: String,
        method: String = "GET",
        headers: Map<String, String> = emptyMap(),
        body: String? = null,
        maxBytes: Int = 256 * 1024
    ): HttpResult = withContext(Dispatchers.IO) {
        val target = normalizeUrl(url)
            ?: return@withContext HttpResult(
                ok = false, status = 0, url = url, contentType = "", body = "",
                error = "地址不合法（只支持 http/https，且不访问内网）"
            )
        val verb = method.trim().uppercase().ifBlank { "GET" }
        val started = System.currentTimeMillis()
        runCatching {
            val payload = body.orEmpty()
            val reqBody = when (verb) {
                "GET", "HEAD", "DELETE" -> null
                else -> payload.toRequestBody(
                    headers.entries.firstOrNull { it.key.equals("Content-Type", true) }?.value
                        ?.toMediaTypeOrNull()
                        ?: "application/json; charset=utf-8".toMediaTypeOrNull()
                )
            }
            val builder = Request.Builder().url(target).header("User-Agent", UA)
            headers.forEach { (k, v) -> if (k.isNotBlank() && !k.equals("User-Agent", true)) builder.header(k, v) }
            if (verb == "HEAD") builder.head() else builder.method(verb, reqBody)
            client.newCall(builder.build()).execute().use { resp ->
                val bytes = readCapped(resp.body.byteStream(), maxBytes)
                val charset = runCatching { resp.body.contentType()?.charset(Charsets.UTF_8) }.getOrNull()
                val text = decode(bytes.first, charset)
                HttpResult(
                    ok = resp.isSuccessful,
                    status = resp.code,
                    url = resp.request.url.toString(),
                    contentType = resp.header("Content-Type").orEmpty().substringBefore(';').trim(),
                    body = text,
                    truncated = bytes.second,
                    ms = System.currentTimeMillis() - started
                )
            }
        }.getOrElse { e ->
            HttpResult(
                ok = false, status = 0, url = target, contentType = "", body = "",
                ms = System.currentTimeMillis() - started,
                error = e.message?.take(160) ?: e.javaClass.simpleName
            )
        }
    }

    /** 读流但不超过上限，返回 (字节, 是否被截断)。 */
    fun readCapped(input: java.io.InputStream, maxBytes: Int): Pair<ByteArray, Boolean> {
        val out = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
        val buf = ByteArray(16 * 1024)
        var total = 0
        var truncated = false
        while (true) {
            val n = runCatching { input.read(buf) }.getOrDefault(-1)
            if (n <= 0) break
            val room = maxBytes - total
            if (room <= 0) { truncated = true; break }
            val take = minOf(n, room)
            out.write(buf, 0, take)
            total += take
            if (take < n) { truncated = true; break }
        }
        runCatching { input.close() }
        return out.toByteArray() to truncated
    }

    /** 有 charset 就用，没有先试 UTF-8，失败退 GB18030（老中文站点常见）。 */
    fun decode(bytes: ByteArray, charset: java.nio.charset.Charset?): String {
        if (charset != null) return runCatching { String(bytes, charset) }.getOrDefault("")
        val strict = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        if (strict != null) return strict
        return runCatching { String(bytes, charset("GB18030")) }.getOrDefault(String(bytes, Charsets.UTF_8))
    }

    /** JSON 就缩进，别的原样返回（太长截断）。 */
    fun pretty(body: String, limit: Int = 3000): String {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return "（空响应）"
        val formatted = runCatching {
            when {
                trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
                trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
                else -> trimmed
            }
        }.getOrDefault(trimmed)
        return if (formatted.length > limit) formatted.take(limit) + "\n…（已截断，共 ${formatted.length} 字）" else formatted
    }

    /** 把 `k=v&k2=v2` 或 JSON 对象拼成 query 串。 */
    fun query(params: Map<String, String>): String = params.entries.joinToString("&") { (k, v) ->
        URLEncoder.encode(k, "UTF-8") + "=" + URLEncoder.encode(v, "UTF-8")
    }
}
