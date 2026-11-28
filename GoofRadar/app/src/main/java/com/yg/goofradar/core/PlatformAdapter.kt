package com.yg.goofradar.core

import android.content.Context
import com.yg.goofradar.model.Listing
import com.yg.goofradar.model.Platform
import com.yg.goofradar.model.RadarSettings
import com.yg.goofradar.net.GenericJsonApi
import com.yg.goofradar.net.Links
import com.yg.goofradar.net.RemoteApi
import com.yg.goofradar.net.WebViewScraper
import com.yg.goofradar.net.XianyuApi

/** 采集适配器：每个平台两条通道（接口直连 / WebView），远程模式优先 */
interface PlatformAdapter {
    val platform: Platform
    suspend fun search(keyword: String, page: Int, s: RadarSettings): List<Listing>
}

object Adapters {
    fun forPlatform(p: Platform, ctx: Context): PlatformAdapter = when (p) {
        Platform.XIANYU -> XianyuAdapter(ctx)
        Platform.ZHUANZHUAN -> ZhuanzhuanAdapter(ctx)
        Platform.AIHUISHOU -> AihuishouAdapter(ctx)
    }
}

/** 闲鱼：mtop 直连 → WebView 兜底 */
class XianyuAdapter(private val ctx: Context) : PlatformAdapter {
    override val platform = Platform.XIANYU

    override suspend fun search(keyword: String, page: Int, s: RadarSettings): List<Listing> {
        if (s.remoteUrl.isNotBlank()) {
            return RemoteApi.search(s.remoteUrl, platform, keyword, page)
        }

        if (s.xianyuCookie.isNotBlank()) {
            val viaApi = runCatching { XianyuApi.search(keyword, page, s.xianyuCookie) }
                .onFailure { RadarLog.add("闲鱼 mtop 失败：${it.message}") }
                .getOrDefault(emptyList())
            if (viaApi.isNotEmpty()) return viaApi
        }

        return WebViewScraper(ctx).scrape(
            platform = platform,
            url = Links.searchUrl(platform, keyword),
            cookie = s.xianyuCookie
        )
    }
}

/** 转转：接口直连 → WebView 兜底 */
class ZhuanzhuanAdapter(private val ctx: Context) : PlatformAdapter {
    override val platform = Platform.ZHUANZHUAN

    override suspend fun search(keyword: String, page: Int, s: RadarSettings): List<Listing> {
        if (s.remoteUrl.isNotBlank()) {
            return RemoteApi.search(s.remoteUrl, platform, keyword, page)
        }

        val viaApi = runCatching { GenericJsonApi.search(platform, keyword, page, s.zhuanzhuanCookie) }
            .onFailure { RadarLog.add("转转直连失败：${it.message}") }
            .getOrDefault(emptyList())
        if (viaApi.isNotEmpty()) return viaApi

        return WebViewScraper(ctx).scrape(
            platform = platform,
            url = Links.searchUrl(platform, keyword),
            cookie = s.zhuanzhuanCookie
        )
    }
}

/** 爱回收：接口直连 → WebView 兜底 */
class AihuishouAdapter(private val ctx: Context) : PlatformAdapter {
    override val platform = Platform.AIHUISHOU

    override suspend fun search(keyword: String, page: Int, s: RadarSettings): List<Listing> {
        if (s.remoteUrl.isNotBlank()) {
            return RemoteApi.search(s.remoteUrl, platform, keyword, page)
        }

        val viaApi = runCatching { GenericJsonApi.search(platform, keyword, page, "") }
            .onFailure { RadarLog.add("爱回收直连失败：${it.message}") }
            .getOrDefault(emptyList())
        if (viaApi.isNotEmpty()) return viaApi

        return WebViewScraper(ctx).scrape(
            platform = platform,
            url = Links.searchUrl(platform, keyword)
        )
    }
}
