package dev.willy1236.hanglisten

import android.app.Application

class HangListenApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}
