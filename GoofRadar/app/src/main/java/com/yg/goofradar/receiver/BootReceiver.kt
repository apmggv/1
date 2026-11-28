package com.yg.goofradar.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.yg.goofradar.core.Notify
import com.yg.goofradar.data.Store
import com.yg.goofradar.service.RadarService

/** 开机 / 应用更新后自动恢复雷达 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val s = Store.get(context).settings()
        if (!s.running) return
        if (s.keywords.isEmpty()) return
        Notify.ensureChannels(context)
        runCatching { RadarService.start(context) }
    }
}
