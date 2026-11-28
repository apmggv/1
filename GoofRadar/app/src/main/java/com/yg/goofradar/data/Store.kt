package com.yg.goofradar.data

import android.content.Context
import com.yg.goofradar.model.Listing
import com.yg.goofradar.model.RadarSettings
import org.json.JSONArray
import org.json.JSONObject

/**
 * 轻量本地存储：设置 / 已见指纹 / 结果缓存 / 翻译缓存 / 汇率缓存。
 * 用 SharedPreferences 存 JSON，零数据库依赖，方便直接编译。
 */
class Store private constructor(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    private val lock = Any()

    private val seen = LinkedHashSet<String>()
    private val translations = HashMap<String, String>()
    private var seenDirty = false
    private var trDirty = false

    init {
        runCatching {
            val arr = JSONArray(prefs.getString(K_SEEN, "[]") ?: "[]")
            for (i in 0 until arr.length()) seen.add(arr.optString(i))
        }
        runCatching {
            val o = JSONObject(prefs.getString(K_TR, "{}") ?: "{}")
            val it = o.keys()
            while (it.hasNext()) {
                val k = it.next()
                translations[k] = o.optString(k)
            }
        }
    }

    // ---------- 设置 ----------

    fun settings(): RadarSettings {
        val raw = prefs.getString(K_SETTINGS, null) ?: return RadarSettings()
        return runCatching { RadarSettings.fromJson(JSONObject(raw)) }.getOrElse { RadarSettings() }
    }

    fun saveSettings(s: RadarSettings) {
        prefs.edit().putString(K_SETTINGS, s.toJson().toString()).apply()
    }

    // ---------- 去重 ----------

    fun isSeen(key: String): Boolean = synchronized(lock) { seen.contains(key) }

    fun remember(keys: Collection<String>) {
        if (keys.isEmpty()) return
        synchronized(lock) {
            for (k in keys) {
                seen.remove(k)
                seen.add(k)
            }
            trimSeen()
            seenDirty = true
        }
    }

    fun seenCount(): Int = synchronized(lock) { seen.size }

    fun clearSeen() = synchronized(lock) {
        seen.clear()
        seenDirty = true
    }

    private fun trimSeen() {
        if (seen.size <= SEEN_CAP) return
        val it = seen.iterator()
        while (seen.size > SEEN_CAP && it.hasNext()) {
            it.next()
            it.remove()
        }
    }

    // ---------- 结果缓存 ----------

    fun cache(): List<Listing> {
        val raw = prefs.getString(K_CACHE, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<Listing>(arr.length())
            for (i in 0 until arr.length()) {
                out.add(Listing.fromJson(arr.optJSONObject(i) ?: continue))
            }
            out
        }.getOrElse { emptyList() }
    }

    fun saveCache(list: List<Listing>) {
        val arr = JSONArray()
        list.take(CACHE_CAP).forEach { arr.put(it.toJson()) }
        prefs.edit().putString(K_CACHE, arr.toString()).apply()
    }

    // ---------- 翻译缓存 ----------

    fun tr(key: String): String? = synchronized(lock) { translations[key] }

    fun putTr(key: String, value: String) = synchronized(lock) {
        translations[key] = value
        if (translations.size > TR_CAP) {
            val it = translations.keys.iterator()
            var drop = translations.size - TR_CAP
            while (it.hasNext() && drop > 0) {
                it.next()
                it.remove()
                drop--
            }
        }
        trDirty = true
    }

    // ---------- 汇率 ----------

    fun fxJson(): String? = prefs.getString(K_FX, null)

    fun fxTs(): Long = prefs.getLong(K_FX_TS, 0L)

    fun saveFx(json: String) {
        prefs.edit().putString(K_FX, json).putLong(K_FX_TS, System.currentTimeMillis()).apply()
    }

    // ---------- 落盘 ----------

    fun flush() {
        val editor = prefs.edit()
        var write = false
        synchronized(lock) {
            if (seenDirty) {
                val arr = JSONArray()
                seen.forEach { arr.put(it) }
                editor.putString(K_SEEN, arr.toString())
                seenDirty = false
                write = true
            }
            if (trDirty) {
                val o = JSONObject()
                translations.forEach { (k, v) -> o.put(k, v) }
                editor.putString(K_TR, o.toString())
                trDirty = false
                write = true
            }
        }
        if (write) editor.apply()
    }

    companion object {
        private const val PREF = "goof_radar"
        private const val K_SETTINGS = "settings"
        private const val K_SEEN = "seen"
        private const val K_CACHE = "cache"
        private const val K_TR = "tr"
        private const val K_FX = "fx"
        private const val K_FX_TS = "fx_ts"

        private const val SEEN_CAP = 6000
        private const val CACHE_CAP = 300
        private const val TR_CAP = 3000

        @Volatile
        private var inst: Store? = null

        fun get(context: Context): Store =
            inst ?: synchronized(this) {
                inst ?: Store(context.applicationContext).also { inst = it }
            }
    }
}
