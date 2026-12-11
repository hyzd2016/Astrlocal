package com.astrlocal.ai.core

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * 把「文件在哪」变成「点一下就打开」。
 *
 * 优先 MT 管理器（看代码、改文件都方便），没有就交给系统文件管理器，再不行弹分享。
 * 以前 AI 只会说「成品在 xxx 目录里」，用户还得自己去翻文件管理器。
 */
object FileJump {

    /** MT 管理器的包名：正式版和共存版都试一遍。 */
    private val mtPackages = listOf("bin.mt.plus", "bin.mt.plus.canary")

    fun isMtInstalled(context: Context): Boolean = mtPackages.any { pkg ->
        runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess
    }

    fun mimeOf(file: File): String = when (file.extension.lowercase()) {
        "apk" -> "application/vnd.android.package-archive"
        "zip" -> "application/zip"
        "json" -> "application/json"
        "txt", "md", "log", "kt", "java", "py", "js", "ts", "sh", "html", "css", "xml", "csv" -> "text/plain"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "pdf" -> "application/pdf"
        "mp4" -> "video/mp4"
        "mp3", "wav" -> "audio/*"
        else -> "*/*"
    }

    /**
     * 打开一个文件。返回一句人话，方便直接显示在界面上。
     *
     * 用 FileProvider 而不是 `file://`：Android 7 以后直接传 file:// 会抛
     * FileUriExposedException，而 MT 和系统文件管理器都认 content://。
     */
    fun open(context: Context, file: File): String {
        if (!file.exists()) return "文件不存在：${file.name}"
        val authority = "${context.packageName}.files"
        val uri = runCatching { FileProvider.getUriForFile(context, authority, file) }.getOrNull()
            ?: return "无法生成文件链接（FileProvider 未注册）"

        val mime = mimeOf(file)

        // 1) MT 管理器
        for (pkg in mtPackages) {
            val intent = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, mime)
                .setPackage(pkg)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) return "已用 MT 管理器打开"
        }

        // 2) 系统文件管理器 / 关联应用
        val sys = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(sys) }.isSuccess) return "已打开"

        // 3) 分享兜底
        val share = Intent(Intent.ACTION_SEND)
            .setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(share, "打开方式")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return if (runCatching { context.startActivity(chooser) }.isSuccess) {
            "没有能直接打开的应用，已弹出分享"
        } else {
            "这台设备上没有可用的打开方式"
        }
    }

    /** 给界面上「路径」旁边显示用：太长就中间省略。 */
    fun prettyPath(file: File, max: Int = 52): String {
        val p = file.absolutePath
        if (p.length <= max) return p
        val head = p.take(max / 2 - 2)
        val tail = p.takeLast(max / 2 - 2)
        return "$head…$tail"
    }
}
