package com.astrlocal.ai.core

/**
 * Curated catalogue. ModelScope has no public search endpoint any more, so we ship a
 * hand-picked list of repos that are known to host plain GGUF files and resolve the exact
 * quant at download time (see [ModelScope.pickQuant]).
 *
 * Every repo below was verified against
 * `GET https://www.modelscope.cn/api/v1/models/{repo}/repo/files?Revision=master&Recursive=true`
 * — a 404 here would mean a dead "下载" button, so please re-check before adding new rows.
 */
data class ModelEntry(
    val id: String,
    val repo: String,
    val title: String,
    val family: String,
    val params: String,
    val approxMb: Int,
    val nativeCtx: Int,
    val blurb: String,
    val tags: List<String>,
    val quants: List<String> = listOf("Q4_K_M", "Q4_K_S", "IQ4_XS", "UD-Q4_K_XL", "Q5_K_M", "Q3_K_M", "Q8_0")
) {
    val shortName: String get() = title.substringBefore(" ·")
}

object ModelCatalog {

    val entries: List<ModelEntry> = listOf(
        // ---------------------------------------------------------------- 极速 / 低内存
        ModelEntry(
            id = "qwen3-0.6b-tiny",
            repo = "unsloth/Qwen3-0.6B-GGUF",
            title = "Qwen3 0.6B · 轻量",
            family = "Qwen3",
            params = "0.6B",
            approxMb = 300,
            nativeCtx = 32768,
            blurb = "两百多兆就能跑的中文模型，4GB 内存的老机也能对话。",
            tags = listOf("中文", "极速", "低内存"),
            quants = listOf("UD-IQ2_XXS", "UD-IQ2_M", "Q2_K", "Q3_K_M", "Q4_K_M", "UD-Q4_K_XL")
        ),
        ModelEntry(
            id = "qwen2.5-0.5b",
            repo = "Qwen/Qwen2.5-0.5B-Instruct-GGUF",
            title = "Qwen2.5 0.5B · 极速版",
            family = "Qwen2.5",
            params = "0.5B",
            approxMb = 420,
            nativeCtx = 32768,
            blurb = "最小的可用中文对话模型。任何手机都能跑，适合先验证整条链路。",
            tags = listOf("中文", "极速", "低内存")
        ),
        ModelEntry(
            id = "llama3.2-1b",
            repo = "unsloth/Llama-3.2-1B-Instruct-GGUF",
            title = "Llama 3.2 1B · 英文小钢炮",
            family = "Llama",
            params = "1B",
            approxMb = 820,
            nativeCtx = 131072,
            blurb = "英文流畅、体积很小，适合日常摘要与翻译。",
            tags = listOf("英文", "极速", "长上下文"),
            quants = listOf("UD-Q4_K_XL", "Q4_K_M", "UD-Q3_K_XL", "Q5_K_M", "Q8_0")
        ),
        ModelEntry(
            id = "qwen3-0.6b",
            repo = "Qwen/Qwen3-0.6B-GGUF",
            title = "Qwen3 0.6B · 混合推理",
            family = "Qwen3",
            params = "0.6B",
            approxMb = 610,
            nativeCtx = 32768,
            blurb = "支持思考模式的新一代小模型，体积比同级 Qwen2.5 更小。",
            tags = listOf("中文", "思考模式", "极速"),
            quants = listOf("Q8_0", "Q4_K_M", "Q4_0")
        ),

        // ---------------------------------------------------------------- 均衡
        ModelEntry(
            id = "qwen2.5-1.5b",
            repo = "Qwen/Qwen2.5-1.5B-Instruct-GGUF",
            title = "Qwen2.5 1.5B · 均衡版",
            family = "Qwen2.5",
            params = "1.5B",
            approxMb = 1020,
            nativeCtx = 32768,
            blurb = "质量与速度的最佳平衡点，8GB 内存机型的默认推荐。",
            tags = listOf("中文", "均衡", "推荐")
        ),
        ModelEntry(
            id = "qwen2.5-coder-1.5b",
            repo = "Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF",
            title = "Qwen2.5 Coder 1.5B · 写代码",
            family = "Qwen2.5-Coder",
            params = "1.5B",
            approxMb = 1050,
            nativeCtx = 32768,
            blurb = "专攻代码补全与解释，手机上看报错、改脚本够用。",
            tags = listOf("代码", "均衡", "推荐")
        ),
        ModelEntry(
            id = "llama3.2-3b",
            repo = "bartowski/Llama-3.2-3B-Instruct-GGUF",
            title = "Llama 3.2 3B · 通用",
            family = "Llama",
            params = "3B",
            approxMb = 2020,
            nativeCtx = 131072,
            blurb = "Meta 官方对话模型的社区量化版，长上下文能力强。",
            tags = listOf("英文", "长上下文", "进阶")
        ),
        ModelEntry(
            id = "gemma3-1b",
            repo = "google/gemma-3-1b-it-qat-q4_0-gguf",
            title = "Gemma 3 1B · 量化感知",
            family = "Gemma",
            params = "1B",
            approxMb = 960,
            nativeCtx = 32768,
            blurb = "Google 官方 QAT 量化版，英文与多语言表现均衡。",
            tags = listOf("英文", "Google", "低耗"),
            quants = listOf("Q4_0", "q4_0", "Q4_K_M")
        ),
        ModelEntry(
            id = "qwen3-1.7b",
            repo = "Qwen/Qwen3-1.7B-GGUF",
            title = "Qwen3 1.7B · 混合推理",
            family = "Qwen3",
            params = "1.7B",
            approxMb = 1830,
            nativeCtx = 32768,
            blurb = "思考/非思考双模式，中文问答比同尺寸 Qwen2.5 更稳。",
            tags = listOf("中文", "思考模式", "均衡"),
            quants = listOf("Q8_0", "Q4_K_M", "Q4_0")
        ),
        ModelEntry(
            id = "deepseek-r1-1.5b",
            repo = "unsloth/DeepSeek-R1-Distill-Qwen-1.5B-GGUF",
            title = "DeepSeek R1 蒸馏 1.5B · 会推理",
            family = "DeepSeek-R1",
            params = "1.5B",
            approxMb = 1120,
            nativeCtx = 32768,
            blurb = "先想再答的推理模型，数学与逻辑题比同级通用模型强。",
            tags = listOf("中文", "推理", "推荐"),
            quants = listOf("Q4_K_M", "UD-Q4_K_XL", "Q5_K_M", "Q3_K_M", "Q8_0")
        ),

        // ---------------------------------------------------------------- 进阶
        ModelEntry(
            id = "qwen2.5-3b",
            repo = "Qwen/Qwen2.5-3B-Instruct-GGUF",
            title = "Qwen2.5 3B · 进阶版",
            family = "Qwen2.5",
            params = "3B",
            approxMb = 1900,
            nativeCtx = 32768,
            blurb = "推理和写作明显更强，需要 12GB 以上内存才跑得舒服。",
            tags = listOf("中文", "进阶", "高内存")
        ),
        ModelEntry(
            id = "qwen2.5-coder-3b",
            repo = "Qwen/Qwen2.5-Coder-3B-Instruct-GGUF",
            title = "Qwen2.5 Coder 3B · 写代码",
            family = "Qwen2.5-Coder",
            params = "3B",
            approxMb = 1950,
            nativeCtx = 32768,
            blurb = "能读整份文件、写小项目，手机端最强代码模型之一。",
            tags = listOf("代码", "进阶")
        ),
        ModelEntry(
            id = "phi3.5-mini",
            repo = "bartowski/Phi-3.5-mini-instruct-GGUF",
            title = "Phi 3.5 mini · 微软小模型",
            family = "Phi",
            params = "3.8B",
            approxMb = 2300,
            nativeCtx = 131072,
            blurb = "微软出品，英文推理密度高，长上下文下依然稳。",
            tags = listOf("英文", "长上下文", "进阶")
        ),
        ModelEntry(
            id = "gemma3-4b",
            repo = "unsloth/gemma-3-4b-it-GGUF",
            title = "Gemma 3 4B · 多语言",
            family = "Gemma",
            params = "4B",
            approxMb = 2380,
            nativeCtx = 32768,
            blurb = "多语言与写作质量突出，12GB 机型推荐。",
            tags = listOf("多语言", "Google", "进阶"),
            quants = listOf("Q4_K_M", "UD-Q4_K_XL", "Q3_K_L", "Q5_K_M", "Q8_0")
        ),
        ModelEntry(
            id = "qwen3-4b",
            repo = "Qwen/Qwen3-4B-GGUF",
            title = "Qwen3 4B · 混合推理",
            family = "Qwen3",
            params = "4B",
            approxMb = 2380,
            nativeCtx = 32768,
            blurb = "手机端最实用的强模型，12GB 内存可跑 Q4_K_M。",
            tags = listOf("中文", "思考模式", "进阶"),
            quants = listOf("Q4_K_M", "Q4_K_S", "Q8_0")
        ),
        ModelEntry(
            id = "qwen3-4b-2507",
            repo = "unsloth/Qwen3-4B-Instruct-2507-GGUF",
            title = "Qwen3 4B 2507 · 免思考",
            family = "Qwen3",
            params = "4B",
            approxMb = 2400,
            nativeCtx = 262144,
            blurb = "2507 新版去掉思考块，回复更快更直接，长文本能力强。",
            tags = listOf("中文", "最新", "长上下文"),
            quants = listOf("Q4_K_M", "UD-Q4_K_XL", "Q3_K_M", "Q5_K_M", "Q8_0")
        ),

        // ---------------------------------------------------------------- 旗舰
        ModelEntry(
            id = "qwen2.5-7b",
            repo = "Qwen/Qwen2.5-7B-Instruct-GGUF",
            title = "Qwen2.5 7B · 旗舰版",
            family = "Qwen2.5",
            params = "7B",
            approxMb = 4700,
            nativeCtx = 32768,
            blurb = "接近桌面级的对话质量，旗舰机型与平板优先。",
            tags = listOf("中文", "旗舰", "16GB+")
        ),
        ModelEntry(
            id = "qwen3-8b",
            repo = "Qwen/Qwen3-8B-GGUF",
            title = "Qwen3 8B · 混合推理",
            family = "Qwen3",
            params = "8B",
            approxMb = 4790,
            nativeCtx = 32768,
            blurb = "最强档，只有 16GB 以上内存的机型建议尝试。",
            tags = listOf("中文", "思考模式", "旗舰"),
            quants = listOf("Q4_K_M", "Q4_K_S", "Q8_0")
        )
    )

    fun byId(id: String): ModelEntry? = entries.firstOrNull { it.id == id }

    /** Smallest first, so the list reads as "start here" on any device. */
    val bySize: List<ModelEntry> get() = entries.sortedBy { it.approxMb }
}