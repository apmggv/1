package com.yg.goofradar.model

import org.json.JSONObject

/** 三个目标平台 */
enum class Platform(val id: String, val label: String, val pkg: String) {
    XIANYU("xianyu", "闲鱼", "com.taobao.idlefish"),
    ZHUANZHUAN("zhuanzhuan", "转转", "com.zhuanzhuan.zhuanzhuan"),
    AIHUISHOU("aihuishou", "爱回收", "com.aihuishou.mobile");

    companion object {
        fun of(id: String?): Platform? = values().firstOrNull { it.id == id }
        fun all(): List<Platform> = values().toList()
        fun labels(): List<String> = values().map { it.label }
    }
}

/** 一条被雷达抓到的商品 */
data class Listing(
    var platform: Platform = Platform.XIANYU,
    var itemId: String = "",
    var title: String = "",
    var titleCn: String? = null,
    var price: Double = 0.0,
    var currency: String = "CNY",
    var priceCny: Double = 0.0,
    var imageUrl: String? = null,
    var url: String = "",
    var seller: String? = null,
    var region: String? = null,
    var isAuction: Boolean = false,
    var endTime: Long = 0L,
    var foundAt: Long = System.currentTimeMillis(),
    var keywordsHit: List<String> = emptyList()
) {
    /** 去重指纹：有商品 ID 时只认 ID，避免卖家改价导致重复推送 */
    val key: String
        get() = if (itemId.isNotBlank()) {
            "${platform.id}:id:$itemId"
        } else {
            "${platform.id}:t:${title.trim().hashCode()}:${price.toInt()}"
        }

    fun priceText(): String {
        val base = if (currency == "CNY") "¥%.2f".format(price) else "%s %.2f".format(currency, price)
        return if (currency != "CNY" && priceCny > 0.0) "$base ≈ ¥%.2f".format(priceCny) else base
    }

    fun shortLine(): String = "${platform.label} · ${priceText()} · ${title}"

    fun toJson(): JSONObject = JSONObject().apply {
        put("platform", platform.id)
        put("itemId", itemId)
        put("title", title)
        put("titleCn", titleCn ?: "")
        put("price", price)
        put("currency", currency)
        put("priceCny", priceCny)
        put("imageUrl", imageUrl ?: "")
        put("url", url)
        put("seller", seller ?: "")
        put("region", region ?: "")
        put("isAuction", isAuction)
        put("endTime", endTime)
        put("foundAt", foundAt)
    }

    companion object {
        fun fromJson(o: JSONObject): Listing = Listing(
            platform = Platform.of(o.optString("platform")) ?: Platform.XIANYU,
            itemId = o.optString("itemId"),
            title = o.optString("title"),
            titleCn = o.optString("titleCn").ifBlank { null },
            price = o.optDouble("price", 0.0),
            currency = o.optString("currency", "CNY"),
            priceCny = o.optDouble("priceCny", 0.0),
            imageUrl = o.optString("imageUrl").ifBlank { null },
            url = o.optString("url"),
            seller = o.optString("seller").ifBlank { null },
            region = o.optString("region").ifBlank { null },
            isAuction = o.optBoolean("isAuction", false),
            endTime = o.optLong("endTime", 0L),
            foundAt = o.optLong("foundAt", System.currentTimeMillis())
        )
    }
}
