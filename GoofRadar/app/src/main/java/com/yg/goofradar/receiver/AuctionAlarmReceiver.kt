package com.yg.goofradar.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.yg.goofradar.core.Keys
import com.yg.goofradar.core.Notify
import com.yg.goofradar.model.Listing
import com.yg.goofradar.model.Platform

/** 拍卖倒计时到点 */
class AuctionAlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val i = intent ?: return
        Notify.ensureChannels(context)

        val platform = Platform.of(i.getStringExtra(Keys.EXTRA_PLATFORM)) ?: Platform.XIANYU
        val title = i.getStringExtra(Keys.EXTRA_TITLE).orEmpty()
        val id = i.getStringExtra(Keys.EXTRA_ID).orEmpty()
        val url = i.getStringExtra(Keys.EXTRA_URL).orEmpty()
        val priceText = i.getStringExtra(Keys.EXTRA_PRICE).orEmpty()
        val end = i.getLongExtra(Keys.EXTRA_END, 0L)
        val lead = i.getIntExtra("lead", 0)

        val priceValue = Regex("([\\d.]+)").find(priceText)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0

        val l = Listing(
            platform = platform,
            itemId = id,
            title = title.ifBlank { "拍卖即将结束" },
            price = priceValue,
            priceCny = priceValue,
            url = url,
            isAuction = true,
            endTime = end
        )

        Notify.postAuction(context, l, lead)
    }
}
