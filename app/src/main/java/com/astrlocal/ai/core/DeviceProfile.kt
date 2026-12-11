package com.astrlocal.ai.core

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import java.io.File

enum class Fit(val label: String, val short: String) {
    RECOMMENDED("推荐", "流畅"),
    GOOD("可运行", "可用"),
    HEAVY("吃力", "偏慢"),
    UNSUPPORTED("不支持", "超限");

    val rank: Int get() = when (this) {
        RECOMMENDED -> 0
        GOOD -> 1
        HEAVY -> 2
        UNSUPPORTED -> 3
    }
}

/**
 * Local hardware fingerprint used to rank the model catalogue. Everything here is read from
 * the device at runtime so the recommendation is honest on any phone.
 */
data class DeviceProfile(
    val deviceName: String,
    val soc: String,
    val abi: String,
    val cores: Int,
    val bigCores: Int,
    val maxFreqMhz: Int,
    val totalRamMb: Int,
    val freeStorageMb: Int,
    val totalStorageMb: Int,
    val androidRelease: String
) {
    /** RAM we can realistically hand to a model after the OS and the app's own baseline. */
    val usableMb: Int get() = (totalRamMb - 1700).coerceAtLeast(600)

    /** Weights budget that still leaves room for the KV cache of a 2K context. */
    val budgetMb: Int get() = (usableMb * 0.66).toInt()

    /** Comfortable: expect several tokens per second and no background kills. */
    val comfortMb: Int get() = (usableMb * 0.42).toInt()

    val threads: Int get() = bigCores.coerceIn(2, 8)

    val ramLabel: String get() = "%.1f GB".format(totalRamMb / 1024.0)
    val storageLabel: String get() = "%.1f GB".format(freeStorageMb / 1024.0)

    fun fit(sizeMb: Int): Fit = when {
        sizeMb <= comfortMb -> Fit.RECOMMENDED
        sizeMb <= budgetMb -> Fit.GOOD
        sizeMb <= usableMb -> Fit.HEAVY
        else -> Fit.UNSUPPORTED
    }

    fun fitLabel(sizeMb: Int): String {
        val f = fit(sizeMb)
        val headroom = sizeMb.toDouble() / usableMb
        return when (f) {
            Fit.RECOMMENDED -> "${f.label} · 余量充足"
            Fit.GOOD -> "${f.label} · 占用 ${(headroom * 100).toInt()}% 可用内存"
            Fit.HEAVY -> "${f.label} · 占用 ${(headroom * 100).toInt()}%，可能卡顿"
            Fit.UNSUPPORTED -> "${f.label} · 超出本机内存"
        }
    }

    /** Suggested context size that still fits the KV cache comfortably. */
    fun suggestedCtx(sizeMb: Int): Int = when (fit(sizeMb)) {
        Fit.RECOMMENDED -> 4096
        Fit.GOOD -> 2048
        Fit.HEAVY -> 1024
        Fit.UNSUPPORTED -> 512
    }

    companion object {
        fun read(context: Context): DeviceProfile {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val totalRamMb = (mi.totalMem / (1024 * 1024)).toInt()

            val stat = StatFs(context.filesDir.absolutePath)
            val freeStorageMb = (stat.availableBytes / (1024 * 1024)).toInt()
            val totalStorageMb = (stat.totalBytes / (1024 * 1024)).toInt()

            val freqs = readCoreFreqs()
            val maxFreq = freqs.maxOrNull() ?: 0
            val bigCores = if (maxFreq > 0) {
                freqs.count { it >= maxFreq * 0.8 }.coerceAtLeast(1)
            } else {
                (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(2)
            }

            val soc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                Build.SOC_MODEL.takeIf { it.isNotBlank() && it != Build.UNKNOWN }
                    ?: Build.HARDWARE
            } else Build.HARDWARE

            return DeviceProfile(
                deviceName = listOf(Build.MANUFACTURER, Build.MODEL)
                    .joinToString(" ")
                    .replaceFirstChar { it.uppercase() },
                soc = soc,
                abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a",
                cores = Runtime.getRuntime().availableProcessors(),
                bigCores = bigCores,
                maxFreqMhz = maxFreq / 1000,
                totalRamMb = totalRamMb,
                freeStorageMb = freeStorageMb,
                totalStorageMb = totalStorageMb,
                androidRelease = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
            )
        }

        private fun readCoreFreqs(): List<Int> {
            val out = mutableListOf<Int>()
            for (i in 0 until Runtime.getRuntime().availableProcessors()) {
                val f = File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq")
                if (f.exists()) {
                    runCatching { out.add(f.readText().trim().toInt()) }
                }
            }
            return out
        }
    }
}
