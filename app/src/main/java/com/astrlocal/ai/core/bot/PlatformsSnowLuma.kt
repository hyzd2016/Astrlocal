package com.astrlocal.ai.core.bot

import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration.Companion.milliseconds

/**
 * SnowLuma —— QQ 的 OneBot v11 运行时（https://github.com/TomyJan/SnowLuma），走**正向 WebSocket**。
 *
 * 和本 App 里「QQ / OneBot v11」（HTTP 上报 + HTTP API，需要公网地址）不同：
 * 这里由 App 主动连 SnowLuma 的 WebSocket 服务器，事件和动作响应都走同一条连接。
 *
 * 用法：SnowLuma WebUI → 网络 → 新建「正向 WebSocket 服务器」→ 记下端口与 token →
 * 这里填 `ws://主机:端口` 和 token（可空）。支持私聊、群聊、图片/表情包、自动同意好友与入群请求。
 *
 * 协议：OneBot v11。动作请求 `{action, params, echo}`，服务端回 `{status, retcode, data, echo}`；
 * 事件是 `post_type = message / meta_event / notice / request`。
 */
class SnowLumaPlatform(
    override val config: PlatformConfig,
    private val http: OkHttpClient,
    private val onMessage: suspend (BotMessage) -> Unit
) : BotPlatform {

    private val _state = MutableStateFlow(PlatformState())
    override val state: StateFlow<PlatformState> = _state.asStateFlow()

    private var job: Job? = null
    private var scopeRef: CoroutineScope? = null

    @Volatile private var running = false
    @Volatile private var generation = 0
    @Volatile private var socket: WebSocket? = null
    @Volatile private var selfId: Long = 0L
    @Volatile private var lastFrameAt = 0L
    @Volatile private var sessionOpened = false
    @Volatile private var sessionAlive = false

    private val wsRaw: String get() = config.value("wsUrl")
    private val token: String get() = config.value("token")
    private val autoApprove: Boolean
        get() = config.value("autoApprove").lowercase() in setOf("true", "1", "yes", "on")

    private val pending = ConcurrentHashMap<String, CompletableDeferred<JSONObject>>()
    private val echoSeq = AtomicLong(0)
    private val groupNames = ConcurrentHashMap<String, String>()

    override fun start(scope: CoroutineScope) {
        if (running) return
        if (wsRaw.isBlank()) {
            _state.value = PlatformState(Phase.ERROR, "缺少 ws:// 地址")
            return
        }
        running = true
        scopeRef = scope
        val gen = ++generation
        _state.value = PlatformState(Phase.STARTING, "连接中")
        job?.cancel()
        job = scope.launch(Dispatchers.IO) {
            var failures = 0
            try {
                while (running && isActive && gen == generation) {
                    var reachedOnline = false
                    try {
                        reachedOnline = session(gen)
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        if (!running || gen != generation) break
                        _state.value = PlatformState(Phase.ERROR, t.message?.take(120) ?: "连接失败")
                    }
                    if (!running || !isActive || gen != generation) break
                    if (reachedOnline) failures = 0 else failures++
                    if (failures >= 6) {
                        _state.value = PlatformState(Phase.ERROR, "连续失败 $failures 次，已停止")
                        running = false
                        break
                    }
                    delay(3_000.milliseconds)
                    if (!running || !isActive || gen != generation) break
                    _state.value = PlatformState(Phase.STARTING, "重连中")
                }
            } finally {
                if (gen == generation && running) {
                    running = false
                    _state.value = PlatformState(Phase.OFF)
                }
            }
        }
    }

    private fun wsUrl(): String {
        val base = wsRaw.trim()
        return when {
            base.startsWith("wss://") || base.startsWith("ws://") -> base
            base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
            base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
            else -> "ws://$base"
        }
    }

    private suspend fun session(gen: Int): Boolean {
        val startedAt = System.currentTimeMillis()
        sessionOpened = false
        sessionAlive = false
        selfId = 0L
        val url = wsUrl()
        val closed = CompletableDeferred<Unit>()
        lastFrameAt = System.currentTimeMillis()

        val builder = Request.Builder().url(url)
        if (token.isNotBlank()) builder.header("Authorization", "Bearer $token")

        val listener = object : WebSocketListener() {

            override fun onOpen(webSocket: WebSocket, response: Response) {
                sessionOpened = true
                _state.value = PlatformState(Phase.STARTING, "已连接，等待账号信息")
                // 主动问一次登录信息：既能拿到 self_id，也能确认动作通道是通的
                val echo = "login-" + echoSeq.incrementAndGet()
                webSocket.send(
                    JSONObject()
                        .put("action", "get_login_info")
                        .put("params", JSONObject())
                        .put("echo", echo)
                        .toString()
                )
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                sessionAlive = true
                lastFrameAt = System.currentTimeMillis()
                try {
                    handleFrame(webSocket, text)
                } catch (t: Throwable) {
                    _state.value = PlatformState(_state.value.phase, "解析失败：${t.message?.take(80).orEmpty()}")
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (running && gen == generation) {
                    val code = response?.code
                    val why = if (code == 401 || code == 403) {
                        "Access Token 不正确（HTTP $code）"
                    } else {
                        t.message?.take(100) ?: "未知原因"
                    }
                    _state.value = PlatformState(Phase.ERROR, "连接断开：$why")
                }
                closed.complete(Unit)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                closed.complete(Unit)
            }
        }

        val ws = http.newWebSocket(builder.build(), listener)
        socket = ws

        try {
            closed.await()
        } finally {
            if (socket === ws) socket = null
        }
        return sessionOpened && (sessionAlive || System.currentTimeMillis() - startedAt >= 5_000L)
    }

    // ------------------------------------------------------------------ inbound

    private fun handleFrame(webSocket: WebSocket, text: String) {
        val root = runCatching { JSONObject(text) }.getOrNull() ?: return
        val echo = root.optString("echo")

        // 动作响应：带 echo
        if (echo.isNotBlank()) {
            if (echo.startsWith("login-")) {
                val ok = root.optString("status") == "ok" || root.optInt("retcode", -1) == 0
                val data = root.optJSONObject("data")
                val id = data?.optLong("user_id", 0L) ?: 0L
                if (!ok || id <= 0) {
                    val why = root.optString("wording").ifBlank { root.optString("message") }
                        .ifBlank { "未取得登录账号（status=${root.optString("status")}, retcode=${root.optInt("retcode", -1)}）" }
                    _state.value = PlatformState(Phase.ERROR, "登录失败：$why")
                    // 交给重连循环：关掉这条连接，下一轮再试
                    webSocket.close(1000, "login failed")
                    return
                }
                selfId = id
                val nick = data?.optString("nickname").orEmpty()
                _state.value = PlatformState(Phase.ONLINE, "已连接 · " + nick.ifBlank { id.toString() })
                return
            }
            pending.remove(echo)?.complete(root)
            return
        }

        val postType = root.optString("post_type")
        if (postType.isBlank()) return
        val sid = root.optLong("self_id", 0L)
        if (sid > 0) selfId = sid

        when (postType) {
            "meta_event" -> {
                val meta = root.optString("meta_event_type")
                if (meta == "lifecycle" || meta == "heartbeat") {
                    val st = root.optJSONObject("status")
                    val online = st?.optBoolean("online", true) ?: true
                    val good = st?.optBoolean("good", true) ?: true
                    if (online && good) {
                        if (_state.value.phase != Phase.ONLINE) {
                            _state.value = PlatformState(Phase.ONLINE, "已连接")
                        }
                    } else {
                        _state.value = PlatformState(Phase.ERROR, if (!online) "账号已离线" else "收发链路异常")
                    }
                }
            }

            "message" -> handleMessage(root)
            "message_sent" -> Unit // 自己/cli 发出的消息，不回
            "request" -> if (autoApprove) handleRequest(root)
            "notice" -> Unit
        }
    }

    private fun handleMessage(root: JSONObject) {
        if (_state.value.phase != Phase.ONLINE) {
            _state.value = PlatformState(Phase.ONLINE, "已连接")
        }
        val type = root.optString("message_type", "private").ifBlank { "private" }
        val uid = root.optString("user_id")
        val myId = selfId
        if (uid.isNotBlank() && myId > 0 && uid == myId.toString()) return

        val gid = root.optString("group_id")
        val sender = root.optJSONObject("sender")
        val parsed = parseMessage(root.opt("message"), myId)
        val body = parsed.first.trim()
        val attachments = parsed.second
        if (body.isBlank() && attachments.isEmpty()) return

        val isGroup = type == "group"
        val convId = if (isGroup) "group:$gid" else "private:$uid"
        val userName = sender?.optString("card").orEmpty().trim()
            .ifBlank { sender?.optString("nickname").orEmpty().trim() }
            .ifBlank { sender?.optString("nick").orEmpty().trim() }
            .ifBlank { "QQ $uid" }
        val convName = if (isGroup) {
            val cached = groupNames[gid]
            cached ?: "群 $gid"
        } else userName

        val msg = BotMessage(
            platformId = config.id,
            platformName = config.display,
            conversationId = convId,
            conversationName = convName,
            userId = uid,
            userName = userName,
            text = body,
            isGroup = isGroup,
            attachments = attachments
        )
        val host = scopeRef ?: return
        host.launch(Dispatchers.IO) {
            try {
                onMessage(msg)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                _state.value = PlatformState(_state.value.phase, "处理消息失败：${t.message?.take(120).orEmpty()}")
            }
        }
    }

    /**
     * OneBot v11 的 message：字符串（可能带 CQ 码）或段数组 `[{type:"text",data:{text}}, …]`。
     * 返回（正文, 附件列表）。
     */
    private fun parseMessage(message: Any?, myId: Long): Pair<String, List<BotAttachment>> {
        val attachments = ArrayList<BotAttachment>()
        val sb = StringBuilder()

        if (message is String) {
            sb.append(CQ_AT.replace(message) { m ->
                val qq = m.groupValues[1]
                if (qq == myId.toString()) "" else "@$qq "
            })
            CQ_IMAGE.findAll(message).forEach { m ->
                val file = m.groupValues[1].trim()
                if (file.isNotBlank()) attachments.add(BotAttachment(url = file, kind = "image"))
            }
            sb.setLength(0)
            sb.append(CQ_IMAGE.replace(CQ_AT.replace(message) { m ->
                val qq = m.groupValues[1]
                if (qq == myId.toString()) "" else "@$qq "
            }, ""))
            return sb.toString().trim() to attachments
        }

        if (message !is JSONArray) return "" to attachments
        for (i in 0 until message.length()) {
            val seg = message.optJSONObject(i) ?: continue
            val data = seg.optJSONObject("data") ?: JSONObject()
            when (seg.optString("type")) {
                "text" -> sb.append(data.optString("text"))
                "at" -> {
                    val qq = data.optString("qq")
                    if (qq.isNotBlank() && qq != myId.toString()) {
                        val name = data.optString("name").ifBlank { qq }
                        sb.append('@').append(name).append(' ')
                    }
                }

                "image" -> {
                    val file = data.optString("file").ifBlank { data.optString("url") }
                    val url = data.optString("url").ifBlank { file }
                    val summary = data.optString("summary")
                    val sticker = summary.contains("表情") || data.optInt("sub_type", 0) == 1
                    if (url.isNotBlank()) {
                        attachments.add(BotAttachment(url = url, kind = if (sticker) "sticker" else "image"))
                    }
                }

                "mface" -> {
                    val url = data.optString("url")
                    if (url.isNotBlank()) attachments.add(BotAttachment(url = url, kind = "sticker"))
                }

                "face" -> sb.append("[QQ表情]")
                "reply" -> Unit
                else -> Unit
            }
        }
        return sb.toString().trim() to attachments
    }

    private fun handleRequest(root: JSONObject) {
        val flag = root.optString("flag")
        if (flag.isBlank()) return
        val params = JSONObject().put("flag", flag).put("approve", true)
        val action = when (root.optString("request_type")) {
            "friend" -> "set_friend_add_request"
            "group" -> {
                params.put("sub_type", root.optString("sub_type").ifBlank { "add" })
                "set_group_add_request"
            }

            else -> return
        }
        val host = scopeRef ?: return
        host.launch(Dispatchers.IO) {
            runCatching { callAction(action, params) }
        }
    }

    // ------------------------------------------------------------------ outbound

    private suspend fun callAction(action: String, params: JSONObject, timeoutMs: Long = 12_000): Boolean {
        val ws = socket ?: return false
        val echo = "a" + echoSeq.incrementAndGet()
        val reply = CompletableDeferred<JSONObject>()
        pending[echo] = reply
        val frame = JSONObject().put("action", action).put("params", params).put("echo", echo)
        val sent = runCatching { ws.send(frame.toString()) }.getOrDefault(false)
        if (!sent) {
            pending.remove(echo)
            return false
        }
        return try {
            val resp = withTimeoutOrNull(timeoutMs.milliseconds) { reply.await() } ?: return false
            val status = resp.optString("status")
            val retcode = resp.optInt("retcode", 0)
            status == "ok" || status == "async" || retcode == 0
        } finally {
            pending.remove(echo)
        }
    }

    private fun target(conversationId: String): Pair<String, String> {
        val raw = conversationId.trim()
        return when {
            raw.startsWith("group:") -> "group" to raw.removePrefix("group:")
            raw.startsWith("private:") -> "private" to raw.removePrefix("private:")
            raw.startsWith("g:") -> "group" to raw.removePrefix("g:")
            raw.contains(":") && !raw.startsWith("user:") -> "group" to raw.substringAfter(':')
            else -> "private" to raw.removePrefix("user:")
        }
    }

    private suspend fun sendSegments(conversationId: String, message: JSONArray): Boolean {
        val [type, id] = target(conversationId)
        if (id.isBlank()) return false
        val params = JSONObject()
            .put("message_type", type)
            .put("message", message)
            .put("auto_escape", false)
        if (type == "group") params.put("group_id", id.toLongOrNull() ?: id)
        else params.put("user_id", id.toLongOrNull() ?: id)
        return callAction("send_msg", params)
    }

    override suspend fun send(conversationId: String, text: String): Boolean {
        val body = text.trim()
        if (body.isBlank()) return false
        // 单条太长容易被 QQ 拒收：按 3500 字切段
        val chunks = if (body.length <= 3500) listOf(body) else body.chunked(3500)
        var ok = true
        for (chunk in chunks) {
            val arr = JSONArray().put(JSONObject().put("type", "text").put("data", JSONObject().put("text", chunk)))
            ok = sendSegments(conversationId, arr) && ok
        }
        return ok
    }

    override suspend fun sendImage(conversationId: String, bytes: ByteArray, mime: String, caption: String): Boolean {
        if (bytes.isEmpty()) return false
        val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
        val arr = JSONArray()
        if (caption.isNotBlank()) {
            arr.put(JSONObject().put("type", "text").put("data", JSONObject().put("text", caption.take(1000))))
        }
        arr.put(JSONObject().put("type", "image").put("data", JSONObject().put("file", "base64://$b64")))
        return sendSegments(conversationId, arr)
    }

    override suspend fun fetchMedia(ref: String): ByteArray? {
        if (ref.startsWith("base64://")) {
            return runCatching { Base64.decode(ref.removePrefix("base64://"), Base64.DEFAULT) }.getOrNull()
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(Request.Builder().url(ref).get().build()).execute().use { r ->
                    if (!r.isSuccessful) return@use null
                    val b = r.body
                    if (b.contentLength() > MAX_MEDIA) return@use null
                    b.bytes()
                }
            }.getOrNull()
        }
    }

    override fun stop() {
        running = false
        generation++
        selfId = 0L
        job?.cancel()
        job = null
        pending.values.forEach { runCatching { it.cancel() } }
        pending.clear()
        runCatching { socket?.close(1000, "bye") }
        socket = null
        _state.value = PlatformState(Phase.OFF)
    }

    private companion object {
        val CQ_AT = Regex("\\[CQ:at,qq=(\\d+)[^\\]]*\\]")
        val CQ_IMAGE = Regex("\\[CQ:image,[^\\]]*file=([^,\\]]+)[^\\]]*\\]")
    }
}
