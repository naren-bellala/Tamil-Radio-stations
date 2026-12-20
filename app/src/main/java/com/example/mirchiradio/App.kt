package com.example.mirchiradio

import android.app.Application

/** Starts crash reporting before anything else: the phone screen, the player or Android Auto. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Crash.install(this)
        Crash.note("app started")
    }
}
