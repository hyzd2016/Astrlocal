package com.astrlocal.ai

import android.app.Application
import com.astrlocal.ai.core.AppContainer
import com.astrlocal.ai.core.CrashGuard

class App : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        CrashGuard.install(this)
        container = AppContainer(this)
    }
}