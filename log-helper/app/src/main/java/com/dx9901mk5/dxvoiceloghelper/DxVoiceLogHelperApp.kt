package com.dx9901mk5.dxvoiceloghelper

import android.app.Application
import com.dx9901mk5.dxvoiceloghelper.shizuku.ShizukuBridge
import com.dx9901mk5.dxvoiceloghelper.updater.GitHubUpdater

class DxVoiceLogHelperApp : Application() {

    lateinit var updater: GitHubUpdater
        private set

    override fun onCreate() {
        super.onCreate()
        updater = GitHubUpdater()
        ShizukuBridge.init(this)
    }
}
