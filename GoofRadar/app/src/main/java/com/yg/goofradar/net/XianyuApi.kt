package com.yg.goofradar.net

import com.yg.goofradar.model.Listing
import com.yg.goofradar.model.Platform
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * 闲鱼 H5 搜索接口（mtop）。
 *
 * 关键点：
 *  1. appKey 用 H5 的 34839810；
 *  2. sign = md5(token & t & appKey & data)，token 取自 Cookie 的 _m_h5_tk 前段；
 *  3. 必须在请求里带同一个 Cookie，否则 mtop 返回 "令牌为空/签名非法"。
 *
 * Cookie 获取：手机浏览器打开 goofish.com 登录 → 抓包或 DevTools 复制整条 Cookie，
 * 粘到 App 设置页即可。没填 Cookie 时自动降级到 WebView 通道。
 */
object XianyuApi {

    private const val APP_KEY = "34839810"
    private const val API = "mtop.taobao.idlemtopsearch.pc.search"
    private const val VERSION = "1.0"
    private const val HOST = "https://h5api.m.goofish.com/h5/$API/$VERSION/"

    fun token(cookie: String): String =
        Regex("_m_h5_tk=([0-9a-zA-Z_\\-]+)").find(cookie)?.groupValues?.get(1).orEmpty()

    fun md5Hex(input: String): String {
        val bytes = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xff
            if (v < 16) sb.append('0')
            sb.append(Integer.toHexString(v))
        }
        return sb.toString()
    }

    fun sign(token: String, t: String, data: String): String = md5Hex("$token&$t&$APP_KEY&$data")

    suspend fun search(keyword: String, page: Int, cookie: String): List<Listing> {
        val tk = token(cookie)
        if (tk.isBlank()) throw IllegalStateException("闲鱼 Cookie 缺少 _m_h5_tk")

        val payload = JSONObject().apply {
            put("pageNumber", page)
            put("keyword", keyword)
            put("fromFilter", false)
            put("sortValue", "")
            put("sortField", "")
            put("customDistance", "")
            put("searchReqFromPage", "pcSearch")
            put("extraFilterValue", "{}")
            put("userPositionJson", "{}")
        }.toString()

        val t = System.currentTimeMillis().toString()
        val sign = sign(tk, t, payload)

        val url = HOST + "?" + listOf(
            "jsv=2.7.2",
            "appKey=$APP_KEY",
            "t=$t",
            "sign=$sign",
            "v=$VERSION",
            "type=originaljson",
            "accountSite=xianyu",
            "dataType=json",
            "timeout=20000",
            "api=$API",
            "sessionOption=AutoLoginOnly",
            "valueType=originaljson"
        ).joinToString("&")

        val body = Http.postForm(
            url = url,
            form = mapOf("data" to payload),
            headers = mapOf(
                "Referer" to "https://www.goofish.com/",
                "Origin" to "https://www.goofish.com",
                "Content-Type" to Http.formType
            ),
            cookie = cookie
        )

        val json = JSONObject(body)
        val ret = json.optJSONArray("ret")?.optString(0).orEmpty()
        if (ret.isNotBlank() && !ret.contains("SUCCESS")) {
            throw IllegalStateException("mtop 返回：$ret")
        }

        val data = json.optJSONObject("data") ?: throw IllegalStateException("mtop 无 data")
        val explicit = parseResultList(data.optJSONArray("resultList"))
        if (explicit.isNotEmpty()) return explicit

        // 结构变化时用通用扫描兜底
        return ItemMapper.mapAll(Platform.XIANYU, data)
    }

    private fun parseResultList(list: JSONArray?): List<Listing> {
        if (list == null) return emptyList()
        val out = ArrayList<Listing>()
        for (i in 0 until list.length()) {
            val el = list.optJSONObject(i) ?: continue
            val main = el.optJSONObject("data")
                ?.optJSONObject("item")
                ?.optJSONObject("main")
            val ex = main?.optJSONObject("exContent")
            val node = ex ?: main ?: continue

            val args = main.optJSONObject("clickParam")?.optJSONObject("args")
            val mapped = ItemMapper.map(Platform.XIANYU, node) ?: continue

            if (mapped.itemId.isBlank()) {
                mapped.itemId = args?.optString("item_id")?.takeIf { it.isNotBlank() }
                    ?: args?.optString("id")?.takeIf { it.isNotBlank() }
                    ?: ""
            }
            if (mapped.itemId.isBlank()) {
                mapped.itemId = Regex("(\\d{8,})").find(node.toString())?.groupValues?.get(1).orEmpty()
            }
            if (mapped.url.isBlank() && mapped.itemId.isNotBlank()) {
                mapped.url = Links.detailUrl(Platform.XIANYU, mapped.itemId)
            }

            // 拍卖剩余时间（"剩余 1 天 2 小时" 之类）
            if (mapped.endTime == 0L) {
                val blob = node.toString()
                val m = Regex("(\\d+)\\s*天\\s*(\\d+)\\s*小时").find(blob)
                if (m != null) {
                    val d = m.groupValues[1].toLongOrNull() ?: 0L
                    val h = m.groupValues[2].toLongOrNull() ?: 0L
                    mapped.endTime = System.currentTimeMillis() + (d * 24 + h) * 3_600_000L
                    mapped.isAuction = true
                }
            }
            if (mapped.title.isNotBlank()) out.add(mapped)
        }
        return out.distinctBy { it.key }
    }
}
