package com.yg.goofradar.core

import com.yg.goofradar.data.Store
import com.yg.goofradar.model.Listing
import com.yg.goofradar.net.Http
import org.json.JSONObject

/**
 * 货币换算：拉一次全量汇率（相对 CNY），本地缓存 6 小时，离线也能换算。
 * 数据源：open.er-api.com（免 key）。
 */
class FxRates(private val store: Store) {

    private val ttl = 6 * 3_600_000L

    suspend fun refreshIfNeeded() {
        val fresh = System.currentTimeMillis() - store.fxTs() < ttl && store.fxJson() != null
        if (fresh) return
        runCatching {
            val body = Http.get("https://open.er-api.com/v6/latest/CNY")
            val o = JSONObject(body)
            val rates = o.optJSONObject("rates") ?: return@runCatching
            store.saveFx(rates.toString())
            RadarLog.add("汇率已更新")
        }.onFailure { RadarLog.add("汇率拉取失败：${it.message}") }
    }

    fun rateToCny(currency: String): Double {
        if (currency.equals("CNY", true)) return 1.0
        val raw = store.fxJson() ?: return 0.0
        val r = runCatching { JSONObject(raw).optDouble(currency.uppercase(), 0.0) }.getOrDefault(0.0)
        return if (r > 0.0) 1.0 / r else 0.0
    }

    fun apply(l: Listing) {
        if (l.currency.equals("CNY", true)) {
            l.priceCny = l.price
            return
        }
        val rate = rateToCny(l.currency)
        if (rate > 0.0) l.priceCny = l.price * rate
    }
}
