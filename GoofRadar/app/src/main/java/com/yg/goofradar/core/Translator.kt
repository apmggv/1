package com.yg.goofradar.core

import com.yg.goofradar.data.Store
import com.yg.goofradar.net.Http
import org.json.JSONArray
import org.json.JSONTokener
import java.net.URLEncoder

/**
 * 标题翻译（外文 → 中文），带本地缓存，避免重复消耗额度。
 * 主通道：Google gtx（免 key）；备用：MyMemory（免 key）。
 * 要换成百度/DeepL/自建，只改 google() 一个函数即可。
 */
class Translator(private val store: Store) {

    fun needsTranslation(text: String): Boolean {
        val cjk = text.count { it.code in 0x4E00..0x9FFF }
        val latin = text.count { it.isLetter() && it.code < 128 }
        return latin >= 4 && cjk * 3 < latin
    }

    suspend fun toZh(text: String): String? {
        if (text.isBlank()) return null
        val cacheKey = "zh:$text"
        store.tr(cacheKey)?.let { return it }
        if (!needsTranslation(text)) return null

        val out = google(text, "zh-CN")
            ?: myMemory(text, "en", "zh-CN")
        if (!out.isNullOrBlank()) store.putTr(cacheKey, out)
        return out
    }

    suspend fun toEn(text: String): String? {
        if (text.isBlank()) return null
        val cacheKey = "en:$text"
        store.tr(cacheKey)?.let { return it }
        val hasCjk = text.any { it.code in 0x4E00..0x9FFF }
        if (!hasCjk) return null
        val out = google(text, "en") ?: return null
        store.putTr(cacheKey, out)
        return out
    }

    private suspend fun google(text: String, tl: String): String? {
        val q = URLEncoder.encode(text, "UTF-8")
        val endpoints = listOf(
            "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$tl&dt=t&q=$q",
            "https://translate.google.com/translate_a/single?client=gtx&sl=auto&tl=$tl&dt=t&q=$q"
        )
        for (u in endpoints) {
            val body = runCatching { Http.get(u) }.getOrNull() ?: continue
            val root = runCatching { JSONTokener(body).nextValue() }.getOrNull()
            if (root !is JSONArray) continue
            val seg = root.optJSONArray(0) ?: continue
            val sb = StringBuilder()
            for (i in 0 until seg.length()) {
                val part = seg.optJSONArray(i) ?: continue
                sb.append(part.optString(0))
            }
            val s = sb.toString().trim()
            if (s.isNotBlank()) return s
        }
        return null
    }

    private suspend fun myMemory(text: String, from: String, to: String): String? {
        val q = URLEncoder.encode(text.take(480), "UTF-8")
        val u = "https://api.mymemory.translated.net/get?q=$q&langpair=$from|$to"
        val body = runCatching { Http.get(u) }.getOrNull() ?: return null
        return runCatching {
            org.json.JSONObject(body)
                .optJSONObject("responseData")
                ?.optString("translatedText")
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }
}
