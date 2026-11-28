package com.yg.goofradar.net

import com.yg.goofradar.model.Listing
import com.yg.goofradar.model.Platform
import org.json.JSONArray
import org.json.JSONObject

/**
 * 字段别名映射器：把任意平台的商品对象统一成 Listing。
 * 需要适配新版页面时，只要往下面的别名表里加名字。
 */
object ItemMapper {

    private val ID = listOf("itemId", "infoId", "id", "item_id", "goodsId", "productId", "goodsNo", "tid", "objectId")
    private val TITLE = listOf("title", "itemTitle", "goodsTitle", "name", "subject", "showTitle", "subtitle")
    private val PRICE = listOf("price", "salePrice", "currentPrice", "priceInfo", "promotionPrice", "reservePrice", "amount")
    private val IMAGE = listOf("picUrl", "imgUrl", "image", "coverUrl", "mainPic", "img", "pic", "cover", "thumb")
    private val SELLER = listOf("userNick", "sellerNick", "nick", "userName", "sellerName", "shopName")
    private val REGION = listOf(
        "area", "region", "city", "location", "sellerArea", "areaName", "address", "itemArea"
    )
    private val URLS = listOf("url", "link", "detailUrl", "itemUrl", "jumpUrl", "targetUrl")
    private val END = listOf("endTime", "auctionEndTime", "endTimeMillis", "expireTime", "deadline")

    fun map(platform: Platform, o: JSONObject): Listing? {
        val title = text(o, TITLE)?.trim() ?: return null
        if (title.length < 2) return null

        val id = text(o, ID)?.filter { it.isDigit() || it == '-' } ?: ""
        val price = number(o, PRICE) ?: 0.0
        val rawUrl = text(o, URLS).orEmpty()

        var img = text(o, IMAGE)
        if (img != null && img.startsWith("//")) img = "https:$img"

        val endTime = endTime(o)

        val url = when {
            rawUrl.startsWith("http") -> rawUrl
            id.isNotBlank() -> Links.detailUrl(platform, id)
            else -> ""
        }

        val titleHasAuction = title.contains("拍卖") || title.contains("竞拍") || title.contains("出价")
        val isAuction = endTime > 0L || o.optBoolean("isAuction", false) || o.optBoolean("auction", false) || titleHasAuction

        return Listing(
            platform = platform,
            itemId = id,
            title = title,
            price = price,
            currency = detectCurrency(o, title),
            imageUrl = img,
            url = url,
            seller = text(o, SELLER),
            region = text(o, REGION),
            isAuction = isAuction,
            endTime = endTime
        )
    }

    /** 批量映射并按“像商品”的程度排序 */
    fun mapAll(platform: Platform, root: Any?): List<Listing> {
        val objs = JsonScan.objects(root)
        val scored = objs.mapNotNull { o ->
            val l = runCatching { map(platform, o) }.getOrNull() ?: return@mapNotNull null
            val score = score(o)
            if (score < 2) null else l to score
        }
        return scored.sortedByDescending { it.second }
            .map { it.first }
            .distinctBy { it.key }
            .filter { it.price > 0.0 || it.itemId.isNotBlank() }
            .take(120)
    }

    private fun score(o: JSONObject): Int {
        var s = 0
        if (text(o, TITLE) != null) s += 2
        if (number(o, PRICE) != null) s += 2
        if (text(o, ID) != null) s += 1
        if (text(o, IMAGE) != null) s += 1
        if (text(o, REGION) != null) s += 1
        return s
    }

    // ---------- 取值助手 ----------

    private fun text(o: JSONObject, keys: List<String>): String? {
        for (k in keys) {
            if (!o.has(k) || o.isNull(k)) continue
            val v = o.opt(k)
            val s = when (v) {
                is String -> v
                is Number -> v.toString()
                is JSONObject -> v.optString("text").ifBlank {
                    v.optString("value").ifBlank { v.optString("desc").ifBlank { v.optString("name") } }
                }

                is JSONArray -> buildString {
                    for (i in 0 until minOf(v.length(), 6)) {
                        val e = v.opt(i)
                        when (e) {
                            is JSONObject -> append(e.optString("text")).append(e.optString("value"))
                            null -> Unit
                            else -> append(e.toString())
                        }
                    }
                }

                else -> null
            }
            if (!s.isNullOrBlank() && s != "null") return s
        }
        return null
    }

    private fun number(o: JSONObject, keys: List<String>): Double? {
        for (k in keys) {
            if (!o.has(k) || o.isNull(k)) continue
            val v = o.opt(k)
            when (v) {
                is Number -> return v.toDouble()
                is String -> num(v)?.let { return it }
                is JSONObject -> {
                    listOf("text", "value", "price", "amount").firstNotNullOfOrNull { kk ->
                        val s = v.optString(kk)
                        if (s.isBlank()) null else num(s)
                    }?.let { return it }
                }

                is JSONArray -> {
                    val sb = StringBuilder()
                    for (i in 0 until v.length()) {
                        val e = v.opt(i)
                        if (e is JSONObject) sb.append(e.optString("text"))
                        else if (e is String) sb.append(e)
                    }
                    num(sb.toString())?.let { return it }
                }
            }
        }
        return null
    }

    private fun num(s: String): Double? {
        val m = Regex("(\\d{1,9}(?:\\.\\d{1,2})?)").find(s.replace(",", "")) ?: return null
        return m.groupValues[1].toDoubleOrNull()
    }

    private fun endTime(o: JSONObject): Long {
        for (k in END) {
            val v = o.opt(k)
            val n = when (v) {
                is Number -> v.toLong()
                is String -> v.toLongOrNull()
                else -> null
            } ?: continue
            if (n <= 0L) continue
            return if (n < 10_000_000_000L) n * 1000L else n
        }
        return 0L
    }

    private fun detectCurrency(o: JSONObject, title: String): String {
        val c = o.optString("currency")
        if (c.length == 3) return c.uppercase()
        val blob = title + o.optString("priceText")
        return when {
            blob.contains("US$") || blob.contains("$") -> "USD"
            blob.contains("€") -> "EUR"
            blob.contains("£") -> "GBP"
            blob.contains("HK$") -> "HKD"
            blob.contains("¥") || blob.contains("￥") -> "CNY"
            else -> "CNY"
        }
    }
}
