package com.astrlocal.ai.core.context

import com.astrlocal.ai.core.ChatMessage

/**
 * 长对话压缩（billion-context 的手机精简版）。
 *
 * 桌面版那个插件做的是「把超长上下文分片、摘要、再拼回去」；手机上没必要那么重：
 * 上下文窗口本来就小，只要保证**最近的几轮完整、更早的压缩成一段**，模型就不会在
 * 开头被截断，也不会因为历史太长把 KV cache 撑爆。
 *
 * 这里不额外调用模型做摘要（本地小模型再跑一遍太慢，云端多一次请求也浪费），
 * 用的是「首句抽取」：每条旧消息取前 90 字，最多 10 条。信息密度不高，但足够让
 * 模型知道前面聊过什么、用户提过什么要求。
 */
object ContextPacker {

    data class Packed(
        val messages: List<ChatMessage>,
        val dropped: Int,
        val summary: String
    ) {
        val compressed: Boolean get() = dropped > 0
    }

    private const val SUMMARY_HEAD = "【早前对话摘要】"
    private const val SUMMARY_TAIL = "（以上是更早对话的压缩，细节可能不全；需要时请让用户重述。）"
    private const val MAX_LINES = 10
    private const val LINE_CHARS = 90

    /** 最近几轮保留多少预算：总预算的 60%，剩下留给摘要与模型自己的输出。 */
    private const val KEEP_RATIO = 0.60f

    /**
     * @param history 不含正在生成的这条 assistant
     * @param budgetChars 估算的字符预算（≈ tokens × 2）
     */
    fun pack(history: List<ChatMessage>, budgetChars: Int): Packed {
        if (history.size <= 2 || budgetChars <= 0) return Packed(history, 0, "")

        val total = history.sumOf { cost(it) }
        if (total <= budgetChars) return Packed(history, 0, "")

        val keepBudget = (budgetChars * KEEP_RATIO).toInt().coerceAtLeast(200)
        val keep = ArrayList<ChatMessage>()
        var used = 0
        for (m in history.asReversed()) {
            val c = cost(m)
            if (used + c > keepBudget && keep.isNotEmpty()) break
            keep.add(0, m)
            used += c
        }
        // 一条都没保住（单条消息就超预算）时，至少留下最后一条，别把整段对话清空
        if (keep.isEmpty()) keep.add(history.last())

        val droppedCount = history.size - keep.size
        if (droppedCount <= 0) return Packed(history, 0, "")

        val dropped = history.take(droppedCount)
        val lines = ArrayList<String>(MAX_LINES)
        for (m in dropped) {
            val body = m.content.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
            if (body.isBlank()) continue
            val cut = if (body.length > LINE_CHARS) body.take(LINE_CHARS) + "…" else body
            val who = if (m.isUser) "用户" else "助手"
            lines += "· $who：$cut"
            if (lines.size >= MAX_LINES) break
        }
        if (lines.isEmpty()) return Packed(keep, droppedCount, "")

        val summary = buildString {
            append(SUMMARY_HEAD).append('\n')
            append(lines.joinToString("\n"))
            append('\n').append(SUMMARY_TAIL)
        }
        val summaryMsg = ChatMessage(role = "system", content = summary)
        return Packed(listOf(summaryMsg) + keep, droppedCount, summary)
    }

    private fun cost(m: ChatMessage): Int = m.content.length + 24
}