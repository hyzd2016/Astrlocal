package com.astrlocal.ai.core

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * 后台保活。
 *
 * 安卓上「后台常驻」不是一个开关能搞定的，真实有效的只有三件事：
 *  1. 前台服务 + 常驻通知（已完成，见 BotService）；
 *  2. 让用户把 App 加进电池优化白名单（否则 Doze 会掐掉长轮询）；
 *  3. 部分国产 ROM 还需要在系统设置里允许「自启动 / 后台运行」——这个没有 API，只能引导。
 *
 * 这层只负责探测状态与发起系统弹窗，不做「杀不死」的黑科技（那类常驻会显著耗电）。
 */
object KeepAlive {

    /** 是否已经不受电池优化限制。 */
    fun isIgnoringBattery(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        return runCatching {
            val manager = context.getSystemService(PowerManager::class.java)
            manager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
        }.getOrDefault(false)
    }

    /** 弹「忽略电池优化」系统对话框。国产 ROM 可能直接拒绝，此时回退到设置列表。 */
    @SuppressLint("BatteryLife")
    fun requestIgnoreBattery(context: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrElse { openBatterySettings(context) }

    fun openBatterySettings(context: Context): Boolean = runCatching {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    /** 打开本应用的系统详情页 —— 自启动/后台运行权限都在那一层。 */
    fun openAppSettings(context: Context): Boolean = runCatching {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    /** 一行状态文案，给设置页显示。 */
    fun statusText(context: Context): String = when {
        isIgnoringBattery(context) -> "已加入电池优化白名单 · 后台可长时间待机"
        else -> "未加入白名单：息屏十几分钟后长轮询可能被系统冻结"
    }
}