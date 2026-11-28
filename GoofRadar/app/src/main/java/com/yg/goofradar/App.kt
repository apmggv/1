package com.yg.goofradar

import android.app.Application
import com.yg.goofradar.core.Notify
import com.yg.goofradar.data.Store

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Notify.ensureChannels(this)
        Store.get(this).flush()
    }
}
