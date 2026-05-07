package com.sakthisaran.freedon

import android.app.Application
import timber.log.Timber

class FreedomApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
        }
    }
}
