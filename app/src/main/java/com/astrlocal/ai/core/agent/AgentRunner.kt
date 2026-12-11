package com.astrlocal.ai.core.agent

import com.astrlocal.ai.core.AppContainer
import com.astrlocal.ai.core.ChatMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** 执行过的一步操作，给界面显示用。 */
data class AgentStep(
    val index: Int,
    val tool: String,
    val arg: String,
    val result: String,
    val ok: Boolean
)

/** 需要用户点头的操作（写文件）。 */
data class AskRequest(
    val tool: String,
    val path: String,
    val preview: String
)

/**
 * 让模型「自己动手」的执行器。
 *
 * 思路很朴素：每一轮把「任务 + 已经做过的步骤」丢给模型，要求它只输出一条 JSON 动作；
 * 我们执行这条动作、把结果追加到步骤里，再问下一轮，直到它输出 finish。
 *
 * 没有用 function calling，因为本地 GGUF 模型大多不支持 tools 参数；提示词 + JSON 约束
 * 在小模型上反而更稳。
 */
class AgentRunner(private val container: AppContainer) {

    private val _steps = MutableStateFlow<List<AgentStep>>(emptyList())
    val steps: StateFlow<List<AgentStep>> = _steps.asStateFlow()

    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _status = MutableStateFlow("")
    val status: StateFlow<String> = _status.asStateFlow()

    @Volatile
    private var job: Job? = null

    fun stop() {
        job?.cancel()
        container.engine.stop()
        _status.value = "已停止"
    }

    fun reset() {
        _steps.value = emptyList()
        _status.value = ""
    }

    /**
     * 跑一个任务。[ask] 在需要用户确认时被调用（目前只有写文件），返回 true 表示允许直接改原文件。
     */
    suspend fun run(task: String, ask: suspend (AskRequest) -> Boolean): String = withContext(Dispatchers.IO) {
        _running.value = true
        _steps.value = emptyList()
        _status.value = "正在读取屏幕…"
        var answer = ""
        try {
            var round = 0
            while (round < MAX_ROUNDS) {
                round++
                if (round > 1) _status.value = "第 $round 轮思考…"
                val userPrompt = buildString {
                    append("现在时间：").append(container.timeLine()).append('\n')
                    append("任务：").append(task).append("\n\n")
                    if (!Automation.ready) {
                        append("注意：无障碍服务没有开启，涉及点按/滑动的操作会失败。\n\n")
                    }
                    append("已执行步骤：\n")
                    val done = _steps.value
                    if (done.isEmpty()) {
                        append("（还没有执行任何操作）\n")
                    } else {
                        done.takeLast(8).forEach { s ->
                            append("- ").append(s.tool).append(' ').append(s.arg.take(120))
                                .append(" → ").append(s.result.take(300)).append('\n')
                        }
                    }
                    append("\n现在请输出下一步的动作，只输出一个 JSON 对象。")
                }

                val raw = generate(SYSTEM, userPrompt)
                val json = extractJson(raw)
                if (json == null) {
                    // 模型没按格式来：把它当成最终答复，省得死循环
                    answer = raw.trim()
                    _status.value = "完成"
                    break
                }

                val tool = json.optString("tool").ifBlank { json.optString("action") }.trim()
                val args = json.optJSONObject("args") ?: json.optJSONObject("arguments") ?: JSONObject()

                if (tool == "finish" || tool == "done" || tool == "answer") {
                    answer = args.optString("answer").ifBlank { args.optString("text") }.ifBlank { raw.trim() }
                    record(round, tool, "", "任务结束", true)
                    _status.value = "完成"
                    break
                }

                _status.value = describe(tool, args)
                val (result, ok) = execute(tool, args, ask)
                record(round, tool, argLabel(tool, args), result, ok)
            }
            if (answer.isBlank()) {
                answer = "执行了 ${_steps.value.size} 步，但没有得到明确结论。可以看看下面的步骤记录。"
            }
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            _status.value = "出错：${t.message}"
            answer = "执行中断：${t.message ?: t.javaClass.simpleName}"
        } finally {
            _running.value = false
        }
        answer
    }

    // ---------------------------------------------------------------- 模型调用

    private suspend fun generate(system: String, user: String): String {
        val remote = container.activeRemote
        return if (remote != null) {
            container.remote.chat(
                ep = remote,
                systemPrompt = system,
                messages = listOf("user" to user),
                temperature = 0.2f,
                maxTokens = 512,
                onToken = {}
            )
        } else {
            val s = container.settings.value.copy(
                maxTokens = 512,
                temperature = 0.2f,
                systemPrompt = system
            )
            val (text, _) = container.engine.generate(
                listOf(ChatMessage(role = "user", content = user)), s
            ) { }
            text
        }
    }

    // ---------------------------------------------------------------- 动作执行

    private suspend fun execute(
        tool: String,
        args: JSONObject,
        ask: suspend (AskRequest) -> Boolean
    ): Pair<String, Boolean> = when (tool) {
        "screen", "dump", "observe" -> {
            val dump = Automation.dump(70)
            dump to true
        }

        "tap", "click" -> {
            val i = args.optInt("i", args.optInt("index", -1))
            if (i < 0) "缺少 index" to false else {
                val ok = Automation.tap(i)
                (if (ok) "已点按 [$i]" else "点按失败：找不到控件 [$i]") to ok
            }
        }

        "tap_text", "click_text" -> {
            val text = args.optString("text")
            if (text.isBlank()) "缺少 text" to false else {
                val ok = Automation.tapText(text)
                (if (ok) "已点按「$text」" else "屏幕上没找到「$text」") to ok
            }
        }

        "input", "type", "set_text" -> {
            val text = args.optString("text")
            if (text.isBlank()) "缺少 text" to false else {
                val ok = Automation.input(text)
                (if (ok) "已输入 ${text.length} 个字" else "没有找到可输入的输入框") to ok
            }
        }

        "swipe" -> {
            val dir = args.optString("dir").ifBlank { args.optString("direction") }
            val dx: Int
            val dy: Int
            when (dir.lowercase()) {
                "up" -> { dx = 0; dy = -600 }
                "down" -> { dx = 0; dy = 600 }
                "left" -> { dx = -600; dy = 0 }
                "right" -> { dx = 600; dy = 0 }
                else -> {
                    dx = args.optInt("dx", 0)
                    dy = args.optInt("dy", -500)
                }
            }
            val ok = Automation.swipe(dx, dy)
            ("滑动 ${if (dx == 0) if (dy < 0) "向上" else "向下" else if (dx < 0) "向左" else "向右"}" to ok)
        }

        "back", "home", "recents", "notifications" -> {
            val ok = when (tool) {
                "back" -> Automation.back()
                "home" -> Automation.home()
                "recents" -> Automation.recents()
                else -> Automation.notifications()
            }
            (if (ok) "已执行 $tool" else "执行 $tool 失败") to ok
        }

        "open", "open_app", "launch" -> {
            val q = args.optString("app").ifBlank { args.optString("package") }
            if (q.isBlank()) "缺少 app" to false else {
                val ok = Automation.openApp(q)
                (if (ok) "已打开 $q" else "没找到应用：$q") to ok
            }
        }

        "wait" -> {
            val ms = args.optLong("ms", 800L).coerceIn(100L, 5000L)
            Automation.waitFor(ms)
            "等待 ${ms}ms" to true
        }

        "file_list", "list_files" -> {
            val list = container.workspace.list()
            if (list.isEmpty()) "工作区是空的（${container.workspace.folderLabel}）" to true
            else list.take(60).joinToString("\n") { "${it.path}  ${it.sizeLabel}" } to true
        }

        "file_read", "read_file" -> {
            val path = args.optString("path")
            val text = container.workspace.read(path)
            if (text == null) "读不到文件 $path（不存在或不是文本）" to false
            else text.take(6000) to true
        }

        "file_write", "write_file" -> {
            val path = args.optString("path").ifBlank { "未命名.txt" }
            val content = args.optString("content")
            if (content.isBlank()) "缺少 content" to false else {
                val allowed = ask(AskRequest("file_write", path, content.take(400)))
                if (!allowed) {
                    val saved = container.workspace.write(path, content, forceNew = true)
                    if (saved == null) "写入失败" to false
                    else "用户选择不覆盖原文件，已另存为 ${saved.path}（在「${container.workspace.folderLabel}」里）" to true
                } else {
                    val saved = container.workspace.write(path, content, forceNew = false)
                    if (saved == null) "写入失败" to false
                    else "已写入 ${saved.path}" to true
                }
            }
        }

        "delete_file" -> {
            val path = args.optString("path")
            val ok = container.workspace.delete(path)
            (if (ok) "已删除 $path" else "删除失败 $path") to ok
        }

        else -> "不支持的操作：$tool" to false
    }

    private fun argLabel(tool: String, args: JSONObject): String = when (tool) {
        "tap" -> "[${args.optInt("i", args.optInt("index", -1))}]"
        "tap_text" -> "「${args.optString("text")}」"
        "input" -> "「${args.optString("text").take(20)}」"
        "swipe" -> args.optString("dir").ifBlank { "dx=${args.optInt("dx")} dy=${args.optInt("dy")}" }
        "open" -> args.optString("app").ifBlank { args.optString("package") }
        "file_read", "file_write", "delete_file" -> args.optString("path")
        "wait" -> "${args.optLong("ms", 800)}ms"
        else -> ""
    }

    private fun describe(tool: String, args: JSONObject): String = when (tool) {
        "screen" -> "正在看屏幕…"
        "tap" -> "点一下…"
        "tap_text" -> "找「${args.optString("text")}」…"
        "input" -> "正在输入…"
        "swipe" -> "滑动…"
        "open" -> "打开应用…"
        "file_read" -> "读文件…"
        "file_write" -> "准备写文件…"
        else -> "执行 $tool…"
    }

    private fun record(index: Int, tool: String, arg: String, result: String, ok: Boolean) {
        _steps.value = _steps.value + AgentStep(index, tool, arg, result, ok)
    }

    companion object {
        private const val MAX_ROUNDS = 12

        private val SYSTEM = """
你是 AstrLocal 的「手机操控助手」，可以看屏幕、点按、输入、打开应用，也可以读写用户的工作区文件。
每一轮你只能输出**一个 JSON 对象**，不要输出解释、不要用 markdown 代码块。

可用动作：
{"tool":"screen"}                                  看当前屏幕（首次操作前必须先调用它）
{"tool":"tap","args":{"i":3}}                      点按 screen 列表里序号为 3 的控件
{"tool":"tap_text","args":{"text":"确定"}}          按文字找控件并点它
{"tool":"input","args":{"text":"你好"}}             往当前输入框里写文字
{"tool":"swipe","args":{"dir":"up"}}               滑动，dir 可选 up/down/left/right
{"tool":"open","args":{"app":"微信"}}               按应用名或包名打开应用
{"tool":"back"} / {"tool":"home"} / {"tool":"recents"}
{"tool":"wait","args":{"ms":800}}
{"tool":"file_list"}
{"tool":"file_read","args":{"path":"a.txt"}}
{"tool":"file_write","args":{"path":"a.txt","content":"全文"}}
{"tool":"finish","args":{"answer":"给用户看的总结"}}

规则：
1. 先 screen 再动手；每次操作后如果界面变了，重新 screen 再决定下一步。
2. file_write 会弹窗询问用户是否覆盖原文件，用户拒绝时系统会自动另存为新文件，你要在 finish 里告诉用户最终路径。
3. 最多 12 轮，不要重复同一个失败的操作；连续两次失败就 finish 说明卡在哪。
4. finish 的 answer 用中文、简洁，写清楚做了什么、结果如何。
""".trimIndent()

        /** 从模型输出里抠第一个完整的 JSON 对象。 */
        fun extractJson(raw: String): JSONObject? {
            val text = raw.replace("```json", "```")
            val start = text.indexOf('{')
            if (start < 0) return null
            var depth = 0
            var inStr = false
            var esc = false
            for (i in start until text.length) {
                val c = text[i]
                if (inStr) {
                    when {
                        esc -> esc = false
                        c == '\\' -> esc = true
                        c == '"' -> inStr = false
                    }
                } else {
                    when (c) {
                        '"' -> inStr = true
                        '{' -> depth++
                        '}' -> {
                            depth--
                            if (depth == 0) {
                                val candidate = text.substring(start, i + 1)
                                return runCatching { JSONObject(candidate) }.getOrNull()
                            }
                        }
                    }
                }
            }
            return null
        }
    }
}
