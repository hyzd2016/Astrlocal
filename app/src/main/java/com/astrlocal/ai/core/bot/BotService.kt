package com.astrlocal.ai.core.bot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import com.astrlocal.ai.App
import com.astrlocal.ai.MainActivity
import com.astrlocal.ai.R

/**
 * Keeps the bot online while the app is in the background: message platforms use long polling /
 * websockets, so the process has to stay alive. Foreground service + persistent notification.
 */
class BotService : Service() {

    companion object {
        private const val CHANNEL = "astr_bot"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context) {
            val intent = Intent(context, BotService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, BotService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * 保活用的两个锁：
     *  - PARTIAL_WAKE_LOCK：CPU 不休眠，长轮询/WS 心跳才不会在息屏后掉线；
     *  - WIFI_MODE_FULL_HIGH_PERF：避免息屏后 WiFi 进入省电模式丢包。
     * 两个都是「不亮屏、低功耗」级别，随 service 一起释放，不会长期占着电。
     */
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private fun acquireLocks() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(PowerManager::class.java)
                wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "astr:bot")?.apply {
                    setReferenceCounted(false)
                    acquire(12 * 60 * 60 * 1000L) // 12 小时封顶，service 存活时会重新拿
                }
            } else if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(12 * 60 * 60 * 1000L)
            }
        }
        runCatching {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                wifiLock = wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "astr:wifi")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    private fun releaseLocks() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        wakeLock = null
        wifiLock = null
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val container = (application as? App)?.container
        val count = container?.botStore?.platforms?.value?.count { it.enabled } ?: 0
        val notification = buildNotification(count)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Android 14+：dataSync 单日只有 6 小时额度，机器人是长期在线的常驻用途 → specialUse
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        acquireLocks()
        return START_STICKY
    }

    override fun onDestroy() {
        releaseLocks()
        super.onDestroy()
        runCatching {
            (application as? App)?.container?.bot?.let { if (it.running.value) it.stop() }
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = getSystemService(NotificationManager::class.java)
        if (mgr.getNotificationChannel(CHANNEL) != null) return
        val channel = NotificationChannel(CHANNEL, "机器人常驻", NotificationManager.IMPORTANCE_LOW).apply {
            description = "让消息平台在后台保持在线"
            setShowBadge(false)
        }
        mgr.createNotificationChannel(channel)
    }

    private fun buildNotification(platforms: Int): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP) },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("AstrLocal 机器人运行中")
            .setContentText("$platforms 个消息平台在线 · 本地模型应答")
            .setSmallIcon(R.drawable.ic_stat_bot)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }
}
