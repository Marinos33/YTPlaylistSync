package com.marinos33.ytplaylistsync.services

import android.app.Application
import com.marinos33.ytplaylistsync.services.preferences.PrefsManager
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class ServicesApp : Application() {
    override fun onCreate() {
        super.onCreate()
        PrefsManager.init(this)
    }
}
