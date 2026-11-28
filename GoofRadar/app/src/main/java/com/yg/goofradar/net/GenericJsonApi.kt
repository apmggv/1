package com.yg.goofradar.net

import com.yg.goofradar.model.Listing
import com.yg.goofradar.model.Platform

/**
 * 转转 / 爱回收 的 H5/APP 搜索接口直连尝试。
 * 这两个平台的签名逻辑随版本变动频繁，端点与参数都做成常量，方便现场替换。
 * 直连失败会被适配器自动降级到 WebView 通道。
 */
object GenericJsonApi {

    /** 端点常量：改版时只改这里 */
    private val ENDPOINTS = mapOf(
        Platform.ZHUANZHUAN to "https://m.zhuanzhuan.com/mzhuanzhuan/zzsearch/getSearchList",
        Platform.AIHUISHOU to "https://mall.aihuishou.com/api/search/list"
    )

    private val REFERERS = mapOf(
        Platform.ZHUANZHUAN to "https://m.zhuanzhuan.com/",
        Platform.AIHUISHOU to "https://mall.aihuishou.com/"
    )

    suspend fun search(
        platform: Platform,
        keyword: String,
        page: Int,
        cookie: String
    ): List<Listing> {
        val base = ENDPOINTS[platform] ?: throw IllegalStateException("未配置端点")
        val kw = java.net.URLEncoder.encode(keyword, "UTF-8")
        val url = "$base?keyword=$kw&page=$page&pageSize=30&sort=1"

        val body = Http.get(
            url = url,
            headers = mapOf(
                "Referer" to (REFERERS[platform] ?: ""),
                "Accept" to "application/json, text/plain, */*",
                "X-Requested-With" to "com.zhuanzhuan.zhuanzhuan"
            ),
            cookie = cookie
        )

        val root = runCatching { org.json.JSONTokener(body).nextValue() }.getOrNull()
            ?: throw IllegalStateException("响应非 JSON")

        val items = ItemMapper.mapAll(platform, root)
        if (items.isEmpty()) throw IllegalStateException("直连未解析到商品")
        return items
    }
}
