package com.yg.goofradar.net

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.yg.goofradar.model.Platform

/** 各平台的落地链接：优先 App deeplink，失败回落 Web */
object Links {

    fun detailUrl(p: Platform, id: String): String = when (p) {
        Platform.XIANYU -> "https://www.goofish.com/item?id=$id"
        Platform.ZHUANZHUAN -> "https://m.zhuanzhuan.com/zzdetail?infoId=$id"
        Platform.AIHUISHOU -> "https://www.aihuishou.com/product/$id"
    }

    fun deeplink(p: Platform, id: String): String = when (p) {
        Platform.XIANYU -> "fleamarket://item?id=$id"
        Platform.ZHUANZHUAN -> "zhuanzhuan://detail?infoId=$id"
        Platform.AIHUISHOU -> "aihuishou://product/$id"
    }

    fun searchUrl(p: Platform, keyword: String): String {
        val kw = Uri.encode(keyword)
        return when (p) {
            Platform.XIANYU -> "https://www.goofish.com/search?q=$kw"
            Platform.ZHUANZHUAN -> "https://m.zhuanzhuan.com/mzhuanzhuan/zzsearch/index.html?keyword=$kw"
            Platform.AIHUISHOU -> "https://mall.aihuishou.com/search?keyword=$kw"
        }
    }

    /** 打开商品：先试 App deeplink，再试 Web，最后提示 */
    fun open(ctx: Context, p: Platform, id: String, fallbackUrl: String? = null) {
        val candidates = buildList {
            if (id.isNotBlank()) add(deeplink(p, id))
            if (!fallbackUrl.isNullOrBlank()) add(fallbackUrl)
            if (id.isNotBlank()) add(detailUrl(p, id))
        }
        for (c in candidates) {
            val ok = runCatching {
                val i = Intent(Intent.ACTION_VIEW, Uri.parse(c)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(i)
                true
            }.getOrElse { e ->
                if (e is ActivityNotFoundException) false else throw e
            }
            if (ok) return
        }
        Toast.makeText(ctx, "没有可用的应用打开该链接", Toast.LENGTH_SHORT).show()
    }

    fun copyLink(ctx: Context, text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("listing", text))
        Toast.makeText(ctx, "链接已复制", Toast.LENGTH_SHORT).show()
    }
}
