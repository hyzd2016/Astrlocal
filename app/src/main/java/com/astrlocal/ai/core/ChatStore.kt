package com.astrlocal.ai.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: String,
    val content: String,
    val ts: Long = System.currentTimeMillis(),
    val meta: String = ""
) {
    val isUser: Boolean get() = role == "user"
    val isAssistant: Boolean get() = role == "assistant"
}

data class ChatSession(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "新的对话",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val messages: List<ChatMessage> = emptyList()
)

/** Session store; keeps the whole transcript in one small json file. */
class ChatStore(context: Context) {

    private val file = File(context.filesDir, "chats.json")
    private val _sessions = MutableStateFlow<List<ChatSession>>(emptyList())
    val sessions: StateFlow<List<ChatSession>> = _sessions.asStateFlow()

    private val _activeId = MutableStateFlow("")
    val activeId: StateFlow<String> = _activeId.asStateFlow()

    init {
        load()
    }

    fun active(): ChatSession? = _sessions.value.firstOrNull { it.id == _activeId.value }

    fun newSession(): ChatSession {
        val s = ChatSession()
        _sessions.value = listOf(s) + _sessions.value
        _activeId.value = s.id
        persist()
        return s
    }

    fun select(id: String) {
        _activeId.value = id
    }

    fun delete(id: String) {
        _sessions.value = _sessions.value.filterNot { it.id == id }
        if (_activeId.value == id) _activeId.value = _sessions.value.firstOrNull()?.id ?: ""
        persist()
    }

    fun rename(id: String, title: String) {
        _sessions.value = _sessions.value.map { if (it.id == id) it.copy(title = title) else it }
        persist()
    }

    fun append(sessionId: String, message: ChatMessage) {
        _sessions.value = _sessions.value.map { s ->
            if (s.id != sessionId) s
            else {
                val msgs = s.messages + message
                val title = if (s.messages.isEmpty() && message.isUser) {
                    message.content.trim().replace("\n", " ").take(24).ifBlank { "新的对话" }
                } else s.title
                s.copy(messages = msgs, title = title, updatedAt = System.currentTimeMillis())
            }
        }
        persist()
    }

    fun updateLast(sessionId: String, content: String, meta: String = "") {
        _sessions.value = _sessions.value.map { s ->
            if (s.id != sessionId || s.messages.isEmpty()) s
            else s.copy(
                messages = s.messages.dropLast(1) + s.messages.last().copy(content = content, meta = meta),
                updatedAt = System.currentTimeMillis()
            )
        }
    }

    fun clear(sessionId: String) {
        _sessions.value = _sessions.value.map { if (it.id == sessionId) it.copy(messages = emptyList()) else it }
        persist()
    }

    /**
     * 把 [index] 之后（含它自己）的消息全部丢掉 —— 插件「刷新」按钮用它撤销上一次回答，
     * 再由调用方重新发一遍。
     */
    fun truncateFrom(sessionId: String, index: Int) {
        _sessions.value = _sessions.value.map { s ->
            if (s.id != sessionId || index !in 0..s.messages.size) s
            else s.copy(messages = s.messages.take(index), updatedAt = System.currentTimeMillis())
        }
        persist()
    }

    /** 替换指定消息（插件回答写回时用，避免误伤后面追加的消息）。 */
    fun replace(sessionId: String, messageId: String, content: String, meta: String) {
        _sessions.value = _sessions.value.map { s ->
            if (s.id != sessionId) s
            else s.copy(
                messages = s.messages.map {
                    if (it.id == messageId) it.copy(content = content, meta = meta) else it
                },
                updatedAt = System.currentTimeMillis()
            )
        }
        persist()
    }

    fun exportMarkdown(session: ChatSession): String = buildString {
        appendLine("# ${session.title}")
        appendLine()
        session.messages.forEach {
            appendLine(if (it.isUser) "**我**" else "**AI**")
            appendLine()
            appendLine(it.content)
            appendLine()
        }
    }

    // ------------------------------------------------------------------ persist

    private fun load() {
        if (!file.exists()) {
            _sessions.value = listOf(ChatSession().also { _activeId.value = it.id })
            return
        }
        runCatching {
            val arr = JSONArray(file.readText())
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val msgs = mutableListOf<ChatMessage>()
                    val ma = o.optJSONArray("messages") ?: JSONArray()
                    for (j in 0 until ma.length()) {
                        val m = ma.getJSONObject(j)
                        msgs += ChatMessage(
                            id = m.optString("id", UUID.randomUUID().toString()),
                            role = m.optString("role", "user"),
                            content = m.optString("content", ""),
                            ts = m.optLong("ts", 0L),
                            meta = m.optString("meta", "")
                        )
                    }
                    add(
                        ChatSession(
                            id = o.optString("id", UUID.randomUUID().toString()),
                            title = o.optString("title", "新的对话"),
                            createdAt = o.optLong("createdAt", 0L),
                            updatedAt = o.optLong("updatedAt", 0L),
                            messages = msgs
                        )
                    )
                }
            }
            _sessions.value = list.ifEmpty { listOf(ChatSession()) }
            _activeId.value = _sessions.value.first().id
        }.onFailure {
            _sessions.value = listOf(ChatSession())
            _activeId.value = _sessions.value.first().id
        }
    }

    private fun persist() {
        runCatching {
            val arr = JSONArray()
            _sessions.value.forEach { s ->
                val msgs = JSONArray()
                s.messages.forEach { m ->
                    msgs.put(
                        JSONObject()
                            .put("id", m.id)
                            .put("role", m.role)
                            .put("content", m.content)
                            .put("ts", m.ts)
                            .put("meta", m.meta)
                    )
                }
                arr.put(
                    JSONObject()
                        .put("id", s.id)
                        .put("title", s.title)
                        .put("createdAt", s.createdAt)
                        .put("updatedAt", s.updatedAt)
                        .put("messages", msgs)
                )
            }
            file.writeText(arr.toString())
        }
    }
}
