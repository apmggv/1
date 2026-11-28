package com.yg.goofradar.core

import com.yg.goofradar.model.Listing
import com.yg.goofradar.model.RadarSettings

/** 高级筛选：关键词（OR / AND）、排除词、价格、卖家地区、拍卖限定 */
object Filters {

    fun hits(title: String, s: RadarSettings): List<String> {
        if (s.keywords.isEmpty()) return emptyList()
        val t = title.lowercase()
        return s.keywords.filter { t.contains(it.lowercase()) }
    }

    fun match(l: Listing, s: RadarSettings): Boolean {
        if (l.platform !in s.platforms) return false
        if (l.title.isBlank()) return false

        val t = l.title.lowercase()

        if (s.keywords.isNotEmpty()) {
            val hitCount = s.keywords.count { t.contains(it.lowercase()) }
            if (s.mustAllKeywords) {
                if (hitCount < s.keywords.size) return false
            } else if (hitCount == 0) {
                return false
            }
        }

        if (s.excludeWords.any { t.contains(it.lowercase()) }) return false

        val p = if (l.priceCny > 0.0) l.priceCny else l.price
        if (s.minPrice > 0.0 && p < s.minPrice) return false
        if (s.maxPrice > 0.0 && p > s.maxPrice) return false

        // 地区：填了白名单才判断；平台没给地区时放行（否则会漏掉大量结果）
        if (s.regions.isNotEmpty()) {
            val r = l.region.orEmpty()
            if (r.isNotBlank() && s.regions.none { r.contains(it, ignoreCase = true) }) return false
        }

        if (s.auctionOnly && !l.isAuction) return false

        return true
    }
}
