package com.yg.goofradar.net

import com.yg.goofradar.model.Listing
import com.yg.goofradar.model.Platform
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLEncoder

/**
 * 远程采集器客户端（PC / 小主机上跑 collector/server.py）。
 * 手机只收结果，自身不承担抓取与风控对抗 → 24h 稳定 + 省电。
 */
object RemoteApi {

    suspend fun search(baseUrl: String, platform: Platform, keyword: String, page: Int): List<Listing> {
        val base = baseUrl.trimEnd('/')
        val kw = URLEncoder.encode(keyword, "UTF-8")
        val url = "$base/api/search?platform=${platform.id}&keyword=$kw&page=$page"
        val body = Http.get(url, headers = mapOf("Accept" to "application/json"))

        val root = runCatching { JSONTokener(body).nextValue() }.getOrNull()
            ?: throw IllegalStateException("采集服务响应非 JSON")

        val arr: JSONArray = when (root) {
            is JSONObject -> root.optJSONArray("items") ?: JSONArray()
            is JSONArray -> root
            else -> JSONArray()
        }

        val out = ArrayList<Listing>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val mapped = ItemMapper.map(platform, o) ?: continue
            if (mapped.itemId.isBlank()) mapped.itemId = o.optString("itemId")
            if (mapped.url.isBlank() && mapped.itemId.isNotBlank()) {
                mapped.url = Links.detailUrl(platform, mapped.itemId)
            }
            if (mapped.title.isNotBlank()) out.add(mapped)
        }
        return out.distinctBy { it.key }
    }
}
