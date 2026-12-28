package com.astrlocal.ai.core.net

/**
 * 网页正文抓取：给机器人「读链接」用。
 *
 * 只做文本层面的事：拉 HTML → 去掉 script/style/导航噪音 → 转成纯文本 → 截断。
 * 不执行 JS（手机上没有浏览器内核），也就是说**纯前端渲染的页面只能拿到壳**，
 * 这种情况在结果里会标记 [weak]，让模型别硬编。
 */
data class WebPage(
    val url: String,
    val title: String,
    val text: String,
    val contentType: String,
    val status: Int,
    val weak: Boolean = false,      // 正文太短，可能是 JS 渲染的
    val note: String = ""
) {
    /** 拼进提示词/message 的一行头：`标题 · url · 3200 字` */
    val header: String
        get() = buildString {
            append(title.ifBlank { url })
            if (title.isNotBlank()) append(" · ").append(url)
        }
}

object WebFetch {

    /** 单页最多读多少字节（超过就截断，避免一个 20MB 视频页把内存吃光）。 */
    private const val MAX_BYTES = 1536 * 1024

    suspend fun fetch(url: String, maxChars: Int = 2600): WebPage? {
        val target = HttpApi.normalizeUrl(url) ?: return null
        val resp = HttpApi.call(
            url = target,
            method = "GET",
            headers = mapOf(
                "Accept" to "text/html,application/xhtml+xml,application/json,text/plain;q=0.9,*/*;q=0.8",
                "Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.8",
                // 有些站点对没有 UA 的请求直接 403，UA 在 HttpApi 里统一带
                "Cache-Control" to "no-cache"
            ),
            maxBytes = MAX_BYTES
        )
        if (resp.status <= 0) return null
        if (!resp.ok && resp.body.isBlank()) {
            return WebPage(
                url = target, title = "", text = "", contentType = resp.contentType,
                status = resp.status, note = resp.summary
            )
        }
        val type = resp.contentType.lowercase()
        val body = resp.body
        val isJson = type.contains("json") || body.trimStart().startsWith("{") || body.trimStart().startsWith("[")
        val text: String
        var title = ""
        if (isJson) {
            text = HttpApi.pretty(body, maxChars)
        } else if (type.contains("html") || type.isEmpty() || body.contains("<body", true) || body.contains("<div", true)) {
            title = extractTitle(body)
            text = htmlToText(body, maxChars)
        } else {
            // text/plain、markdown、xml 之类：去掉多余空行直接用
            text = squeeze(body, maxChars)
        }
        val weak = text.length < 120
        return WebPage(
            url = resp.url.ifBlank { target },
            title = title,
            text = if (text.isBlank()) "（这个页面没有可读的正文）" else text,
            contentType = resp.contentType,
            status = resp.status,
            weak = weak,
            note = if (weak) "正文很短，可能是脚本渲染或有反爬" else ""
        )
    }

    /** 一次读多个链接，跳过失败的。 */
    suspend fun fetchAll(urls: List<String>, perPage: Int = 1800, limit: Int = 2): List<WebPage> =
        urls.distinct().take(limit).mapNotNull { u -> runCatching { fetch(u, perPage) }.getOrNull() }

    // ------------------------------------------------------------------ 解析

    private fun extractTitle(html: String): String {
        val raw = Regex("(?is)<title[^>]*>(.*?)</title>").find(html)?.groupValues?.get(1)
            ?: Regex("(?is)<meta[^>]+property=[\"']og:title[\"'][^>]+content=[\"']([^\"']+)").find(html)?.groupValues?.get(1)
            ?: return ""
        return decodeEntities(raw).replace(Regex("\\s+"), " ").trim().take(80)
    }

    /**
     * HTML → 纯文本。
     *
     * 顺序很重要：先整段扔掉 script/style/noscript/svg/iframe（它们的内容里往往有
     * 大量 JS 字符串，直接 strip 标签会把代码漏进正文），再把块级标签变成换行，
     * 最后才去标签、解实体、压空白。
     */
    fun htmlToText(html: String, maxChars: Int): String {
        var s = html
        s = s.replace(Regex("(?is)<!--.*?-->"), " ")
        s = s.replace(Regex("(?is)<(script|style|noscript|svg|canvas|iframe|template|head)[^>]*>.*?</\\1>"), " ")
        s = s.replace(Regex("(?is)<br\\s*/?>"), "\n")
        s = s.replace(Regex("(?is)</?(p|div|section|article|header|footer|li|tr|h[1-6]|blockquote|pre)[^>]*>"), "\n")
        s = s.replace(Regex("(?is)<(td|th)[^>]*>"), " ")
        s = s.replace(Regex("(?s)<[^>]{0,400}>"), "")
        s = decodeEntities(s)
        return squeeze(s, maxChars)
    }

    /** 压空白 + 去重复空行 + 截断。 */
    fun squeeze(text: String, maxChars: Int): String {
        val lines = text.replace('\u00A0', ' ').replace("\r\n", "\n").replace('\r', '\n')
            .split('\n')
            .map { it.replace(Regex("[ \\t\\u000B\\f\\u2000-\\u200A]+"), " ").trim() }
            .filter { it.isNotEmpty() }
        // 连续重复行（导航栏常见）只留一份
        val out = ArrayList<String>(lines.size)
        var prev = ""
        for (line in lines) {
            if (line == prev) continue
            out.add(line)
            prev = line
        }
        val joined = out.joinToString("\n")
        return if (joined.length > maxChars) joined.take(maxChars) + "\n…（正文已截断）" else joined
    }

    private val entities = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'",
        "nbsp" to " ", "ensp" to " ", "emsp" to " ", "middot" to "·", "hellip" to "…",
        "mdash" to "—", "ndash" to "–", "ldquo" to "“", "rdquo" to "”", "lsquo" to "‘",
        "rsquo" to "’", "copy" to "©", "reg" to "®", "trade" to "™", "deg" to "°",
        "times" to "×", "divide" to "÷", "laquo" to "«", "raquo" to "»", "bull" to "•"
    )

    fun decodeEntities(input: String): String {
        var s = input
        // 数字实体 &#123; / &#x1F600;
        s = Regex("&#(x?)([0-9a-fA-F]{1,6});").replace(s) { m ->
            val code = runCatching {
                if (m.groupValues[1].isEmpty()) m.groupValues[2].toInt()
                else m.groupValues[2].toInt(16)
            }.getOrDefault(0)
            if (code in 1..0x10FFFF) String(Character.toChars(code)) else m.value
        }
        // 命名实体（只覆盖常见的那批，其余的保持原样，模型也看得懂）
        s = Regex("&([a-zA-Z]{2,8});").replace(s) { m ->
            entities[m.groupValues[1].lowercase()] ?: m.value
        }
        return s
    }
}
