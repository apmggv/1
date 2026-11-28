package com.yg.goofradar.net

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.yg.goofradar.core.RadarLog
import com.yg.goofradar.model.Listing
import com.yg.goofradar.model.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONTokener
import kotlin.coroutines.resume

/**
 * WebView 通道：加载平台自己的 H5 搜索页，让页面 JS 自己完成签名/风控，
 * 我们再从 DOM 里抽商品卡片。接口被封、改版、需要登录态时，这条通道最抗打。
 *
 * 注意：WebView 必须在主线程创建，且用完必须 destroy，否则内存会一直涨。
 */
class WebViewScraper(private val context: Context) {

    companion object {
        /** 每个平台一个 selector 配置，改版时改这里即可 */
        fun selectors(p: Platform): List<String> = when (p) {
            Platform.XIANYU -> listOf(
                "div[class*='feeds'] a[href*='item']",
                "a[href*='item?id=']",
                "div[class*='search'] a"
            )

            Platform.ZHUANZHUAN -> listOf(
                "a[href*='detail']",
                "a[href*='infoId']",
                "li[class*='item'] a",
                "div[class*='goods'] a"
            )

            Platform.AIHUISHOU -> listOf(
                "a[href*='product']",
                "a[href*='detail']",
                "div[class*='goods'] a",
                "li[class*='product'] a"
            )
        }

        fun searchUrl(p: Platform, keyword: String): String = Links.searchUrl(p, keyword)
    }

    @SuppressLint("SetJavaScriptEnabled")
    suspend fun scrape(
        platform: Platform,
        url: String,
        cookie: String = "",
        timeoutMs: Long = 18_000L
    ): List<Listing> = withContext(Dispatchers.Main.immediate) {
        var web: WebView? = null
        try {
            web = buildWebView(cookie, url)
            val ok = load(web, url, timeoutMs)
            if (!ok) {
                RadarLog.add("${platform.label} WebView 加载超时")
                return@withContext emptyList()
            }
            delay(700)

            val deadline = System.currentTimeMillis() + timeoutMs
            var best: List<Listing> = emptyList()
            var round = 0
            while (System.currentTimeMillis() < deadline && round < 8) {
                round++
                val raw = eval(web, jsExtract(selectors(platform)))
                val items = parse(platform, raw)
                if (items.size > best.size) best = items
                if (best.size >= 4) break
                // 触发懒加载
                eval(web, "window.scrollTo(0, Math.min(document.body.scrollHeight*0.35*$round, document.body.scrollHeight)); 'ok'")
                delay(1400)
            }
            if (best.isEmpty()) RadarLog.add("${platform.label} WebView 未解析到商品")
            best
        } catch (t: Throwable) {
            RadarLog.add("${platform.label} WebView 失败：${t.message}")
            emptyList()
        } finally {
            runCatching {
                web?.stopLoading()
                web?.loadUrl("about:blank")
                web?.removeAllViews()
                web?.destroy()
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildWebView(cookie: String, url: String): WebView {
        val web = WebView(context)
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            userAgentString = Http.UA
            blockNetworkImage = true
            setSupportZoom(false)
        }
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        if (cookie.isNotBlank()) {
            val host = runCatching {
                val u = Uri.parse(url)
                "${u.scheme}://${u.host}"
            }.getOrNull()
            if (!host.isNullOrBlank()) {
                cookie.split(";").map { it.trim() }
                    .filter { it.contains("=") }
                    .forEach { part -> runCatching { cm.setCookie(host, "$part; path=/") } }
            }
        }
        cm.flush()
        return web
    }

    private suspend fun load(web: WebView, url: String, timeoutMs: Long): Boolean =
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                web.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, u: String?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        // 子资源失败不打断，主文档失败由超时兜底
                    }
                }
                web.loadUrl(url)
            }
        } ?: false

    private suspend fun eval(web: WebView, js: String): String? = withTimeoutOrNull(5_000) {
        suspendCancellableCoroutine { cont ->
            runCatching {
                web.evaluateJavascript(js) { r -> if (cont.isActive) cont.resume(r) }
            }.onFailure { if (cont.isActive) cont.resume(null) }
        }
    }

    private fun jsExtract(sels: List<String>): String {
        val arr = sels.joinToString(",") { "'" + it.replace("'", "\\'") + "'" }
        return """
            (function(){
              var sels = [$arr];
              var out = [];
              for (var i=0;i<sels.length && out.length<60;i++){
                var nodes;
                try { nodes = document.querySelectorAll(sels[i]); } catch(e){ continue; }
                for (var j=0;j<nodes.length && out.length<60;j++){
                  var n = nodes[j];
                  var a = (n.tagName && n.tagName.toUpperCase()==='A') ? n : n.querySelector('a');
                  var txt = (n.innerText||n.textContent||'').replace(/\s+/g,' ').trim();
                  if (!txt || txt.length < 4) continue;
                  var img = '';
                  var im = n.querySelector('img');
                  if (im) img = im.src || im.getAttribute('data-src') || '';
                  out.push({href: a? a.href : '', text: txt.slice(0,200), img: img});
                }
              }
              if (out.length === 0){
                var as = document.querySelectorAll('a[href]');
                for (var k=0;k<as.length && out.length<60;k++){
                  var h = as[k].href||'';
                  var t = (as[k].innerText||'').replace(/\s+/g,' ').trim();
                  if (t.length>5 && /item|detail|product|goods/.test(h)) out.push({href:h,text:t.slice(0,200),img:''});
                }
              }
              try { return JSON.stringify(out); } catch(e){ return '[]'; }
            })()
        """.trimIndent()
    }

    private fun parse(platform: Platform, raw: String?): List<Listing> {
        if (raw.isNullOrBlank() || raw == "null") return emptyList()
        val root = runCatching { JSONTokener(raw).nextValue() }.getOrNull() ?: return emptyList()
        val arr: JSONArray = when (root) {
            is String -> runCatching { JSONArray(root) }.getOrNull() ?: return emptyList()
            is JSONArray -> root
            else -> return emptyList()
        }

        val out = ArrayList<Listing>()
        val seenHref = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val href = o.optString("href")
            val text = o.optString("text")
            if (text.isBlank()) continue
            if (href.isNotBlank() && !seenHref.add(href)) continue

            val price = priceOf(text) ?: continue
            val id = idOf(href) ?: ""
            val isAuction = Regex("拍卖|竞拍|出价|剩余").containsMatchIn(text)
            out.add(
                Listing(
                    platform = platform,
                    itemId = id,
                    title = clean(text),
                    price = price,
                    currency = currencyOf(text),
                    imageUrl = o.optString("img").takeIf { it.startsWith("http") },
                    url = if (href.startsWith("http")) href else if (id.isNotBlank()) Links.detailUrl(platform, id) else "",
                    isAuction = isAuction,
                    endTime = endTimeOf(text)
                )
            )
        }
        return out.distinctBy { it.key }
    }

    private fun priceOf(text: String): Double? {
        val m = Regex("[¥￥]\\s*(\\d{1,7}(?:\\.\\d{1,2})?)").find(text)
            ?: Regex("\\b(\\d{2,7}(?:\\.\\d{1,2})?)\\s*元").find(text)
        val v = m?.groupValues?.get(1)?.toDoubleOrNull() ?: return null
        return if (v > 0.0) v else null
    }

    private fun currencyOf(text: String): String = when {
        text.contains("US$") || text.contains("美元") -> "USD"
        text.contains("€") -> "EUR"
        text.contains("HK$") -> "HKD"
        else -> "CNY"
    }

    private fun idOf(href: String): String? {
        if (href.isBlank()) return null
        Regex("[?&](?:id|itemId|infoId|goodsId|productId)=(\\d{6,})").find(href)?.let {
            return it.groupValues[1]
        }
        Regex("/(?:item|detail|product)/(\\d{6,})").find(href)?.let { return it.groupValues[1] }
        return null
    }

    private fun endTimeOf(text: String): Long {
        val m = Regex("(\\d+)\\s*(天|小时|分钟)\\s*(\\d+)?\\s*(小时|分钟)?").find(text) ?: return 0L
        val unit1 = m.groupValues[1].toLongOrNull() ?: return 0L
        val kind1 = m.groupValues[2]
        val unit2 = m.groupValues[3].toLongOrNull() ?: 0L
        val kind2 = m.groupValues[4].ifBlank { "分钟" }
        fun ms(v: Long, k: String) = when (k) {
            "天" -> v * 86_400_000L
            "小时" -> v * 3_600_000L
            else -> v * 60_000L
        }
        val total = ms(unit1, kind1) + if (unit2 > 0) ms(unit2, kind2) else 0L
        return if (total in 60_000L..(30L * 86_400_000L)) System.currentTimeMillis() + total else 0L
    }

    private fun clean(text: String): String {
        var t = text.replace(Regex("\\s+"), " ").trim()
        t = t.replace(Regex("[¥￥]\\s*\\d{1,7}(?:\\.\\d{1,2})?"), "")
        t = t.replace(Regex("^\\d+(\\.\\d+)?\\s*(人想要|人浏览|想要)"), "")
        return t.trim().take(90)
    }
}
