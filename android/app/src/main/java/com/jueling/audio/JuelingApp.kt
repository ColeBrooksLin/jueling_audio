package com.jueling.audio

import android.app.Application
import com.jueling.audio.bridge.CoreRepository

class JuelingApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CoreRepository.init(this)
    }
}
