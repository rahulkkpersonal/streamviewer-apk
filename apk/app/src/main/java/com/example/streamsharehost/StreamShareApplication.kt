package com.example.streamsharehost

import android.app.Application
import com.example.streamsharehost.data.SettingsRepository

class StreamShareApplication : Application() {
    lateinit var settingsRepository: SettingsRepository
        private set

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(this)
        instance = this
    }

    companion object {
        lateinit var instance: StreamShareApplication
            private set
    }
}
