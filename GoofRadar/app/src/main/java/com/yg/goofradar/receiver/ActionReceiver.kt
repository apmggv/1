package com.yg.goofradar.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.yg.goofradar.core.Keys
import com.yg.goofradar.service.RadarService

/** 通知栏按钮回调 */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Keys.ACTION_STOP_RADAR -> RadarService.stop(context)
        }
    }
}
