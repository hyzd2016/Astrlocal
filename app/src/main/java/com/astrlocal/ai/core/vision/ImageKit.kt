package com.astrlocal.ai.core.vision

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.core.graphics.scale
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

/**
 * 图片收纳工具：把「用户随便丢进来的一张图」压成一个安全尺寸。
 *
 * 背景：表情包原来直接存原图、预览时再全尺寸解码。一张 4000×4000 的手机会是
 * 64 MB 位图，保存那一刻第一次解码就可能直接 OOM / 崩在渲染线程——这就是
 * 2.1.x 里「点保存闪退」的来源。这里统一在**入库前**降采样，网格与预览只解小图。
 *
 * GIF / 动图 WebP 不重编码（会把动画压成一张静图），只做尺寸体检。
 */
object ImageKit {

    /** 读流但不超过上限：超大文件在入口就停，别等 readBytes 把内存吃光。超出时多读 1 字节好让调用方判断。 */
    fun readCapped(input: java.io.InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream(minOf(maxBytes + 1, 512 * 1024))
        val buf = ByteArray(32 * 1024)
        var total = 0
        while (total <= maxBytes) {
            val n = runCatching { input.read(buf) }.getOrDefault(-1)
            if (n <= 0) break
            val take = minOf(n, maxBytes + 1 - total)
            out.write(buf, 0, take)
            total += take
        }
        return out.toByteArray()
    }

    /** 只读边界，不解像素。解码不了返回 null。 */    fun bounds(bytes: ByteArray): Pair<Int, Int>? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o) }
        return if (o.outWidth > 0 && o.outHeight > 0) o.outWidth to o.outHeight else null
    }

    /** 从内存字节解码，最长边不超过 [maxSide]。 */
    fun decodeSampled(bytes: ByteArray, maxSide: Int): Bitmap? = runCatching {
        val size = bounds(bytes) ?: return null
        var sample = 1
        while (maxOf(size.first, size.second) / sample > maxSide * 2) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        shrink(raw, maxSide)
    }.getOrNull()

    /** 从文件解码，最长边不超过 [maxSide]。网格/预览用这个，别再全尺寸解。 */
    fun decodeFile(file: File, maxSide: Int): Bitmap? = runCatching {
        if (!file.exists() || file.length() == 0L) return null
        val probe = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, probe)
        if (probe.outWidth <= 0 || probe.outHeight <= 0) return null
        var sample = 1
        while (maxOf(probe.outWidth, probe.outHeight) / sample > maxSide * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
        shrink(raw, maxSide)
    }.getOrNull()

    private fun shrink(raw: Bitmap, maxSide: Int): Bitmap {
        val longest = maxOf(raw.width, raw.height)
        if (longest <= maxSide) return raw
        val ratio = maxSide.toFloat() / longest
        val w = (raw.width * ratio).roundToInt().coerceAtLeast(1)
        val h = (raw.height * ratio).roundToInt().coerceAtLeast(1)
        val scaled = runCatching { raw.scale(w, h) }.getOrNull() ?: return raw
        if (scaled !== raw) raw.recycle()
        return scaled
    }

    /** 是不是会动的格式（GIF / 动图 WebP）——这种不重编码，保住动画。 */
    fun isAnimated(mime: String, bytes: ByteArray): Boolean {
        val m = mime.lowercase()
        if (m.contains("gif")) return true
        if (m.contains("webp")) {
            // RIFF....WEBP 之后出现 ANIM 块才是动图
            return bytes.size > 16 && String(bytes, 0, minOf(bytes.size, 64), Charsets.ISO_8859_1).contains("ANIM")
        }
        return false
    }

    /**
     * 入库前归一化：能解码就压到 [maxSide] 以内（PNG 保透明 / JPEG 更小），
     * 动图与解不开的原样返回。返回 (字节, mime)。
     */
    fun normalize(bytes: ByteArray, mime: String, maxSide: Int = 1024): Pair<ByteArray, String> {
        if (bytes.isEmpty()) return bytes to mime
        if (isAnimated(mime, bytes)) return bytes to mime.ifBlank { "image/gif" }
        val size = bounds(bytes) ?: return bytes to mime
        val longest = maxOf(size.first, size.second)
        val bitmap = decodeSampled(bytes, maxSide) ?: return bytes to mime
        val alreadySmall = longest <= maxSide
        // 小图且格式本来就轻（PNG/JPEG/WebP）就不折腾，保持原始字节
        if (alreadySmall && bytes.size <= 900 * 1024) {
            bitmap.recycle()
            return bytes to mime
        }
        val hasAlpha = bitmap.hasAlpha()
        val out = ByteArrayOutputStream(bytes.size.coerceAtMost(900 * 1024))
        val ok = runCatching {
            if (hasAlpha) bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            else bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
        }.getOrDefault(false)
        bitmap.recycle()
        if (!ok || out.size() == 0) return bytes to mime
        val encoded = out.toByteArray()
        // 压完反而更大就别用
        if (encoded.size >= bytes.size && alreadySmall) return bytes to mime
        return encoded to (if (hasAlpha) "image/png" else "image/jpeg")
    }
}
