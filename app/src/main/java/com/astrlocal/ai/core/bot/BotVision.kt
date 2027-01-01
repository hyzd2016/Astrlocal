package com.astrlocal.ai.core.bot

import android.content.Context
import android.net.Uri
import com.astrlocal.ai.core.vision.Ocr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 入站图片的两条路。
 *
 * 1. 多模态模型：把图直接做成 data URL 交给它（OpenAI 的 `image_url` 格式），它自己会看；
 * 2. 纯文本模型：本机 ML Kit 认字 + 打标签，把结果当成一段说明拼进提示词。
 *
 * 以前机器人「看不见图」不是模型不行，而是平台适配器只取了 `content` 文本，附件在解析那一步
 * 就被丢掉了 —— 连一句 `[图片]` 都没留下，模型自然当没发生过。
 */
object BotVision {

    data class Prepared(
        val dataUrl: String?,     // 只有多模态模型才用得上
        val note: String          // 拼进提示词的人话说明
    )

    /**
     * 一张图最大 6 MB（见 [MAX_MEDIA]）。超大图先拒，避免把内存打满。
     * 返回 null 表示这张图彻底拿不到。
     */
    suspend fun prepare(context: Context, bytes: ByteArray, att: BotAttachment): Prepared? =
        withContext(Dispatchers.IO) {
            if (bytes.isEmpty()) return@withContext null
            val ext = when {
                att.mime.contains("png") -> "png"
                att.mime.contains("webp") -> "webp"
                att.mime.contains("gif") -> "gif"
                else -> "jpg"
            }
            val file = File(context.cacheDir, "bot-media-${System.nanoTime()}.$ext")
            if (!runCatching { file.writeBytes(bytes) }.isSuccess) return@withContext null
            val uri = Uri.fromFile(file)
            try {
                val text = runCatching { Ocr.imageToText(context, uri) }.getOrDefault("").trim()
                val labels = runCatching { Ocr.labelImage(context, uri) }.getOrDefault(emptyList())
                // 表情包大多是小尺寸动图，转成 data URL 对多模态模型没什么信息量，只留 OCR
                val dataUrl = if (att.isSticker) null else runCatching { Ocr.dataUrl(context, uri) }.getOrNull()

                val head = if (att.isSticker) "[表情包]" else "[图片]"
                val parts = ArrayList<String>(2)
                if (labels.isNotEmpty()) parts.add("画面标签：" + labels.joinToString("、"))
                if (text.isNotBlank()) {
                    parts.add("图中文字：「" + text.replace("\n", " ").take(600) + "」")
                }
                val note = if (parts.isEmpty()) {
                    "$head 本机没识别出文字或标签（可能是照片、纯色表情或太模糊）。"
                } else {
                    "$head " + parts.joinToString("；")
                }
                Prepared(dataUrl, note)
            } finally {
                runCatching { file.delete() }
            }
        }

    /** 平台把附件字节交过来；拿不到就返回 null，提示词里会写「图没下载下来」。 */
    suspend fun download(platform: BotPlatform?, att: BotAttachment): ByteArray? {
        if (platform == null) return null
        return runCatching { platform.fetchMedia(att.url) }.getOrNull()
    }
}
