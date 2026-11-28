package com.yg.goofradar.model

import org.json.JSONArray
import org.json.JSONObject

/** 雷达的全部可配置项 */
data class RadarSettings(
    var keywords: List<String> = emptyList(),
    var mustAllKeywords: Boolean = false,
    var excludeWords: List<String> = emptyList(),
    var minPrice: Double = 0.0,
    var maxPrice: Double = 0.0,
    var regions: List<String> = emptyList(),
    var platforms: Set<Platform> = Platform.all().toSet(),
    var intervalSec: Int = 60,
    var auctionLeadMin: Int = 5,
    var notifyNew: Boolean = true,
    var translate: Boolean = true,
    var fxConvert: Boolean = true,
    var auctionOnly: Boolean = false,
    var xianyuCookie: String = "",
    var zhuanzhuanCookie: String = "",
    var remoteUrl: String = "",
    var maxPages: Int = 1,
    var running: Boolean = false
) {
    fun normalized(): RadarSettings = copy(
        intervalSec = intervalSec.coerceIn(30, 3600),
        maxPages = maxPages.coerceIn(1, 5),
        auctionLeadMin = auctionLeadMin.coerceIn(0, 120),
        keywords = keywords.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
        excludeWords = excludeWords.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
        regions = regions.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
        platforms = platforms.ifEmpty { Platform.all().toSet() }
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("keywords", JSONArray(keywords))
        put("mustAll", mustAllKeywords)
        put("exclude", JSONArray(excludeWords))
        put("min", minPrice)
        put("max", maxPrice)
        put("regions", JSONArray(regions))
        put("platforms", JSONArray(platforms.map { it.id }))
        put("interval", intervalSec)
        put("lead", auctionLeadMin)
        put("notify", notifyNew)
        put("translate", translate)
        put("fx", fxConvert)
        put("auctionOnly", auctionOnly)
        put("cookieXy", xianyuCookie)
        put("cookieZz", zhuanzhuanCookie)
        put("remote", remoteUrl)
        put("pages", maxPages)
        put("running", running)
    }

    companion object {
        fun fromJson(o: JSONObject): RadarSettings {
            val ps = mutableSetOf<Platform>()
            o.optJSONArray("platforms")?.let { arr ->
                for (i in 0 until arr.length()) Platform.of(arr.optString(i))?.let { ps.add(it) }
            }
            return RadarSettings(
                keywords = o.optJSONArray("keywords").toStringList(),
                mustAllKeywords = o.optBoolean("mustAll", false),
                excludeWords = o.optJSONArray("exclude").toStringList(),
                minPrice = o.optDouble("min", 0.0),
                maxPrice = o.optDouble("max", 0.0),
                regions = o.optJSONArray("regions").toStringList(),
                platforms = if (ps.isEmpty()) Platform.all().toSet() else ps,
                intervalSec = o.optInt("interval", 60),
                auctionLeadMin = o.optInt("lead", 5),
                notifyNew = o.optBoolean("notify", true),
                translate = o.optBoolean("translate", true),
                fxConvert = o.optBoolean("fx", true),
                auctionOnly = o.optBoolean("auctionOnly", false),
                xianyuCookie = o.optString("cookieXy"),
                zhuanzhuanCookie = o.optString("cookieZz"),
                remoteUrl = o.optString("remote"),
                maxPages = o.optInt("pages", 1),
                running = o.optBoolean("running", false)
            )
        }

        private fun JSONArray?.toStringList(): List<String> {
            if (this == null) return emptyList()
            val out = ArrayList<String>(length())
            for (i in 0 until length()) {
                val s = optString(i)
                if (s.isNotBlank()) out.add(s)
            }
            return out
        }
    }
}
