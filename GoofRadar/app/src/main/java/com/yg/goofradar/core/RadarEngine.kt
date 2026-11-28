package com.yg.goofradar.core

import android.content.Context
import com.yg.goofradar.data.Store
import com.yg.goofradar.model.Listing
import com.yg.goofradar.model.RadarSettings
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * 雷达核心：并发抓取 → 汇率 → 筛选 → 去重 → 翻译 → 拍卖提醒 → 落盘。
 */
class RadarEngine(private val ctx: Context) {

    data class Result(
        val fresh: List<Listing> = emptyList(),
        val all: List<Listing> = emptyList(),
        val errors: List<String> = emptyList(),
        val note: String = ""
    )

    suspend fun scan(input: RadarSettings): Result {
        val s = input.normalized()
        val store = Store.get(ctx)
        val fx = FxRates(store)
        val translator = Translator(store)

        if (s.keywords.isEmpty()) {
            return Result(all = store.cache(), errors = listOf("未设置关键词"), note = "未设置关键词")
        }

        fx.refreshIfNeeded()

        val collected = java.util.Collections.synchronizedList(ArrayList<Listing>())
        val errors = java.util.Collections.synchronizedList(ArrayList<String>())
        val sem = Semaphore(2)

        coroutineScope {
            val jobs = ArrayList<Deferred<Unit>>()
            for (kw in s.keywords) {
                for (p in s.platforms) {
                    jobs += async(Dispatchers.IO) {
                        sem.withPermit {
                            for (page in 1..s.maxPages) {
                                val got = runCatching {
                                    Adapters.forPlatform(p, ctx).search(kw, page, s)
                                }.onFailure { t ->
                                    errors.add("${p.label}·$kw: ${t.message ?: t.javaClass.simpleName}")
                                }.getOrDefault(emptyList())

                                if (got.isEmpty()) break
                                collected.addAll(got)
                                if (got.size < 8) break
                            }
                        }
                    }
                }
            }
            jobs.awaitAll()
        }

        // 合并（同平台同 ID 只留一条）
        val merged = LinkedHashMap<String, Listing>()
        collected.forEach { merged.putIfAbsent(it.key, it) }

        if (s.fxConvert) merged.values.forEach { fx.apply(it) }

        val passed = merged.values
            .onEach { if (it.keywordsHit.isEmpty()) it.keywordsHit = Filters.hits(it.title, s) }
            .filter { Filters.match(it, s) }
            .sortedByDescending { it.foundAt }

        // 首次运行只建基线，避免一次推 200 条把手机炸掉
        val baseline = store.seenCount() == 0
        val fresh = if (baseline) emptyList() else passed.filter { !store.isSeen(it.key) }

        // 翻译（每次最多 12 条，控制请求量）
        if (s.translate) {
            for (l in fresh.take(12)) {
                runCatching { translator.toZh(l.title) }.getOrNull()?.let { l.titleCn = it }
            }
        }

        // 拍卖倒计时
        fresh.filter { it.isAuction && it.endTime > System.currentTimeMillis() }
            .forEach { Reminders.schedule(ctx, it, s.auctionLeadMin) }

        store.remember(passed.map { it.key })
        store.flush()

        val cache = (passed + store.cache())
            .distinctBy { it.key }
            .sortedByDescending { it.foundAt }
            .take(300)
        store.saveCache(cache)

        val note = if (baseline) {
            "首次运行：建立 ${passed.size} 条基线，之后只推新货"
        } else {
            "命中 ${passed.size} 条 · 新货 ${fresh.size} 条"
        }
        RadarLog.add("扫描完成：$note")

        return Result(
            fresh = fresh.sortedByDescending { it.foundAt },
            all = passed,
            errors = errors.toList(),
            note = note
        )
    }
}
