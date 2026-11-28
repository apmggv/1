package com.yg.goofradar.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.yg.goofradar.core.Notify
import com.yg.goofradar.core.RadarBus
import com.yg.goofradar.core.RadarEngine
import com.yg.goofradar.core.RadarLog
import com.yg.goofradar.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 前台服务：24h 轮询循环。
 * 用前台服务而不是 WorkManager，是因为 WorkManager 最小周期 15 分钟，不够“上新立刻推”。
 */
class RadarService : Service() {

    companion object {
        const val ACTION_START = "com.yg.goofradar.START"
        const val ACTION_STOP = "com.yg.goofradar.STOP"
        const val ACTION_SCAN = "com.yg.goofradar.SCAN_ONCE"

        fun start(ctx: Context) {
            val i = Intent(ctx, RadarService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun stop(ctx: Context) {
            val i = Intent(ctx, RadarService::class.java).setAction(ACTION_STOP)
            runCatching { ctx.startService(i) }
        }

        fun scanOnce(ctx: Context) {
            val i = Intent(ctx, RadarService::class.java).setAction(ACTION_SCAN)
            ContextCompat.startForegroundService(ctx, i)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loopJob: Job? = null
    private lateinit var store: Store
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile
    private var scanning = false

    override fun onCreate() {
        super.onCreate()
        store = Store.get(this)
        Notify.ensureChannels(this)
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GoofRadar::radar")?.apply {
            setReferenceCounted(false)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action

        if (action == ACTION_STOP) {
            store.saveSettings(store.settings().copy(running = false))
            loopJob?.cancel()
            loopJob = null
            stopForegroundCompat()
            stopSelf()
            return START_NOT_STICKY
        }

        // 必须尽快 startForeground，否则 5 秒后 ANR/崩溃
        startInForeground("正在准备…")

        when (action) {
            ACTION_SCAN -> {
                scope.launch { tick() }
                // 单次扫描后如果雷达没在跑，就体面退出
                if (!store.settings().running) {
                    scope.launch {
                        delay(90_000)
                        if (!store.settings().running) {
                            stopForegroundCompat()
                            stopSelf()
                        }
                    }
                }
            }

            else -> {
                store.saveSettings(store.settings().copy(running = true))
                startLoop()
            }
        }
        return START_STICKY
    }

    private fun startLoop() {
        if (loopJob?.isActive == true) return
        loopJob = scope.launch {
            while (isActive) {
                val s = store.settings()
                if (!s.running) break
                tick()
                val wait = store.settings().normalized().intervalSec * 1000L
                delay(wait)
            }
        }
    }

    private suspend fun tick() {
        if (scanning) {
            RadarLog.add("上一轮还没跑完，跳过本轮")
            return
        }
        scanning = true
        val s = store.settings().normalized()

        if (s.keywords.isEmpty()) {
            updateNotif("等待关键词：请到 App 里设置关键词")
            scanning = false
            return
        }

        runCatching { wakeLock?.acquire(120_000L) }
        try {
            val result = RadarEngine(this).scan(s)
            RadarBus.post(
                RadarBus.Event(
                    fresh = result.fresh,
                    all = result.all,
                    errors = result.errors,
                    note = result.note
                )
            )
            if (s.notifyNew && result.fresh.isNotEmpty()) {
                Notify.postNew(this, result.fresh)
            }
            updateNotif("${Notify.fmtTime(System.currentTimeMillis())} · ${result.note}")
        } catch (t: Throwable) {
            RadarLog.add("扫描异常：${t.message}")
            updateNotif("扫描异常：${t.message ?: t.javaClass.simpleName}")
        } finally {
            runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
            scanning = false
        }
    }

    private fun startInForeground(text: String) {
        val n = Notify.buildService(this, text, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                Notify.ID_SERVICE,
                n,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(Notify.ID_SERVICE, n)
        }
    }

    private fun updateNotif(text: String) {
        runCatching {
            val n = Notify.buildService(this, text, store.settings().running)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(Notify.ID_SERVICE, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(Notify.ID_SERVICE, n)
            }
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    override fun onDestroy() {
        loopJob?.cancel()
        scope.cancel()
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
