package com.salman.telegramreader

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Telegram.start(this)
    }
}
