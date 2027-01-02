package com.astrlocal.ai

import android.app.Application
import com.astrlocal.ai.core.AppContainer
import com.astrlocal.ai.core.CrashGuard
import com.astrlocal.ai.core.FairMemoryAdapter

class App : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        CrashGuard.install(this)
        container = AppContainer(this)
        // ITGSA 公平运行内存机制：系统 TRIM/KILL 广播 → 释放缓存 / 保存现场并 3 秒内回执
        FairMemoryAdapter.initialize(this)
        FairMemoryAdapter.setListener(object : FairMemoryAdapter.Listener {
            override fun onTrimMemory(): String = container.onFairMemoryTrim()
            override fun onKillMemory(): String {
                container.onFairMemoryKill()
                return "saved"
            }
        })
    }
}