package com.loopandlearn.loopfollow.wear

import android.app.Application

class WatchApp : Application() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        WatchLog.init(this)
        WatchSession.activate(this)
    }

    companion object {
        lateinit var instance: WatchApp
            private set
    }
}
