package com.yg.goofradar.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.yg.goofradar.R
import com.yg.goofradar.model.Listing
import com.yg.goofradar.ui.MainActivity

/** 本地推送（不需要 FCM / 服务器），全部走 NotificationCompat */
object Notify {

    const val CH_NEW = "radar_new"
    const val CH_AUCTION = "radar_auction"
    const val CH_SERVICE = "radar_service"
    const val ID_SERVICE = 9001

    fun ensureChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return

        nm.createNotificationChannel(
            NotificationChannel(CH_NEW, ctx.getString(R.string.ch_new), NotificationManager.IMPORTANCE_HIGH).apply {
                description = ctx.getString(R.string.ch_new_desc)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 120, 60, 120)
                setShowBadge(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_AUCTION, ctx.getString(R.string.ch_auction), NotificationManager.IMPORTANCE_HIGH).apply {
                description = ctx.getString(R.string.ch_auction_desc)
                enableVibration(true)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_SERVICE, ctx.getString(R.string.ch_service), NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
    }

    /** 上新提醒：一条一推（捡漏要快），最多 5 条 + 1 条汇总 */
    fun postNew(ctx: Context, items: List<Listing>) {
        if (items.isEmpty()) return
        val nm = NotificationManagerCompat.from(ctx)
        val shown = items.take(5)

        shown.forEach { l ->
            val body = buildString {
                append(l.priceText())
                l.region?.let { if (it.isNotBlank()) append(" · ").append(it) }
                l.titleCn?.let { if (it.isNotBlank()) append("\n").append(it) }
                if (l.isAuction && l.endTime > 0) append("\n拍卖剩余：").append(fmtLeft(l.endTime))
            }
            val n = NotificationCompat.Builder(ctx, CH_NEW)
                .setSmallIcon(R.drawable.ic_stat_radar)
                .setContentTitle("【${l.platform.label}】${l.title}")
                .setContentText(l.priceText() + (l.region?.let { " · $it" } ?: ""))
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setAutoCancel(true)
                .setGroup("g_radar")
                .setContentIntent(openListing(ctx, l))
                .build()
            post(nm, l.key.hashCode(), n)
        }

        if (items.size > 1) {
            val inbox = NotificationCompat.InboxStyle()
            shown.forEach { inbox.addLine("${it.platform.label} ${it.priceText()} ${it.title.take(28)}") }
            if (items.size > shown.size) inbox.setSummaryText("另有 ${items.size - shown.size} 条")
            val summary = NotificationCompat.Builder(ctx, CH_NEW)
                .setSmallIcon(R.drawable.ic_stat_radar)
                .setContentTitle("命中 ${items.size} 条新宝贝")
                .setStyle(inbox)
                .setGroup("g_radar")
                .setGroupSummary(true)
                .setAutoCancel(true)
                .setContentIntent(openApp(ctx))
                .build()
            post(nm, SUMMARY_ID, summary)
        }
    }

    fun postAuction(ctx: Context, l: Listing, leadMin: Int) {
        val nm = NotificationManagerCompat.from(ctx)
        val title = if (leadMin > 0) "拍卖 ${leadMin} 分钟后结束" else "拍卖即将结束"
        val n = NotificationCompat.Builder(ctx, CH_AUCTION)
            .setSmallIcon(R.drawable.ic_stat_radar)
            .setContentTitle(title)
            .setContentText("${l.platform.label} ${l.priceText()} ${l.title}")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "${l.title}\n当前价：${l.priceText()}\n结束时间：${fmtTime(l.endTime)}"
                )
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openListing(ctx, l))
            .build()
        post(nm, l.key.hashCode() + 7, n)
    }

    fun buildService(ctx: Context, text: String, running: Boolean): Notification {
        val intent = Intent(ctx, MainActivity::class.java)
        val pi = PendingIntent.getActivity(
            ctx, 100, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(ctx, CH_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_radar)
            .setContentTitle(if (running) "捡漏雷达运行中" else "雷达已停止")
            .setContentText(text)
            .setOngoing(running)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pi)
            .build()
    }

    // ---------- 内部 ----------

    private const val SUMMARY_ID = 9002

    private fun post(nm: NotificationManagerCompat, id: Int, n: Notification) {
        try {
            nm.notify(id, n)
        } catch (e: SecurityException) {
            // 用户没给通知权限，静默跳过
            RadarLog.add("通知被系统拒绝：${e.message}")
        }
    }

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 101, Intent(ctx, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun openListing(ctx: Context, l: Listing): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(Keys.EXTRA_PLATFORM, l.platform.id)
            putExtra(Keys.EXTRA_ID, l.itemId)
            putExtra(Keys.EXTRA_TITLE, l.title)
            putExtra(Keys.EXTRA_PRICE, l.priceText())
            putExtra(Keys.EXTRA_URL, l.url)
            putExtra(Keys.EXTRA_END, l.endTime)
        }
        return PendingIntent.getActivity(
            ctx, l.key.hashCode(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun fmtTime(ms: Long): String {
        if (ms <= 0) return "-"
        val sdf = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.CHINA)
        return sdf.format(java.util.Date(ms))
    }

    fun fmtLeft(endMs: Long): String {
        val left = endMs - System.currentTimeMillis()
        if (left <= 0) return "已结束"
        val h = left / 3_600_000
        val m = (left % 3_600_000) / 60_000
        return if (h > 0) "${h}小时${m}分" else "${m}分钟"
    }
}
