package com.yg.goofradar.core

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.yg.goofradar.model.Listing
import com.yg.goofradar.receiver.AuctionAlarmReceiver

/** 拍卖倒计时：AlarmManager 精确定时，到点弹通知并可一键跳原平台 */
object Reminders {

    fun canExact(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return false
        return am.canScheduleExactAlarms()
    }

    fun schedule(ctx: Context, l: Listing, leadMin: Int) {
        if (l.endTime <= 0L) return
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return

        val triggerAt = (l.endTime - leadMin * 60_000L).coerceAtLeast(System.currentTimeMillis() + 1_500L)
        val pi = pending(ctx, l, leadMin)

        try {
            if (canExact(ctx)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
            RadarLog.add("已设定拍卖提醒 ${l.title.take(16)} @ ${Notify.fmtTime(triggerAt)}")
        } catch (e: SecurityException) {
            RadarLog.add("拍卖提醒被系统拒绝：${e.message}")
        }
    }

    fun cancel(ctx: Context, l: Listing) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.cancel(pending(ctx, l, 0)) }
    }

    private fun pending(ctx: Context, l: Listing, leadMin: Int): PendingIntent {
        val i = Intent(ctx, AuctionAlarmReceiver::class.java).apply {
            putExtra(Keys.EXTRA_PLATFORM, l.platform.id)
            putExtra(Keys.EXTRA_ID, l.itemId)
            putExtra(Keys.EXTRA_TITLE, l.title)
            putExtra(Keys.EXTRA_PRICE, l.priceText())
            putExtra(Keys.EXTRA_URL, l.url)
            putExtra(Keys.EXTRA_END, l.endTime)
            putExtra("lead", leadMin)
            // requestCode 固定，避免重复设定时叠加多个
            action = "com.yg.goofradar.AUCTION_${l.key}"
        }
        return PendingIntent.getBroadcast(
            ctx, l.key.hashCode(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
