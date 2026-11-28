package com.yg.goofradar.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.Chip
import com.google.android.material.textfield.TextInputEditText
import com.yg.goofradar.R
import com.yg.goofradar.core.Keys
import com.yg.goofradar.core.Notify
import com.yg.goofradar.core.RadarBus
import com.yg.goofradar.core.Reminders
import com.yg.goofradar.data.Store
import com.yg.goofradar.model.Listing
import com.yg.goofradar.model.Platform
import com.yg.goofradar.net.Links
import com.yg.goofradar.service.RadarService
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var store: Store
    private lateinit var adapter: ListingAdapter
    private lateinit var etKeyword: TextInputEditText
    private lateinit var tvStatus: TextView
    private lateinit var tvHint: TextView
    private lateinit var swipe: SwipeRefreshLayout
    private lateinit var chipBox: LinearLayout
    private lateinit var toolbar: MaterialToolbar

    private val items = ArrayList<Listing>()
    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        store = Store.get(this)
        Notify.ensureChannels(this)

        toolbar = findViewById(R.id.toolbar)
        etKeyword = findViewById(R.id.etKeyword)
        tvStatus = findViewById(R.id.tvStatus)
        tvHint = findViewById(R.id.tvHint)
        swipe = findViewById(R.id.swipe)
        chipBox = findViewById(R.id.chipBox)
        val rv: RecyclerView = findViewById(R.id.rv)

        adapter = ListingAdapter(
            onClick = { showDetail(it) },
            onLongClick = { addReminder(it) }
        )
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = adapter

        setupToolbar()
        setupChips()

        val s = store.settings()
        etKeyword.setText(s.keywords.joinToString(" "))

        swipe.setOnRefreshListener {
            startScan(showToast = false)
        }

        findViewById<View>(R.id.btnScan).setOnClickListener { startScan(showToast = true) }

        tvStatus.setOnLongClickListener {
            showLog()
            true
        }

        loadCache()
        updateStatus()

        askNotificationPermission()

        // 上次是运行状态，进程被杀了要拉起来
        if (s.running && s.keywords.isNotEmpty()) {
            runCatching { RadarService.start(this) }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                RadarBus.events.collect { e -> onScanDone(e) }
            }
        }

        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    // ---------- 初始化 ----------

    private fun setupToolbar() {
        toolbar.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.action_toggle -> {
                    toggleRadar()
                    true
                }

                R.id.action_settings -> {
                    startActivity(Intent(this, SettingsActivity::class.java))
                    true
                }

                else -> false
            }
        }
    }

    @SuppressLint("SetTextI18n")
    private fun setupChips() {
        chipBox.removeAllViews()
        var platforms = store.settings().platforms
        Platform.all().forEach { p ->
            val chip = Chip(this).apply {
                text = p.label
                isCheckable = true
                isChecked = p in platforms
                setOnCheckedChangeListener { _, checked ->
                    platforms = if (checked) platforms + p else platforms - p
                    if (platforms.isEmpty()) platforms = setOf(p)
                    store.saveSettings(store.settings().copy(platforms = platforms))
                }
            }
            chipBox.addView(chip)
        }
    }

    private fun loadCache() {
        items.clear()
        items.addAll(store.cache())
        adapter.submit(items)
        if (items.isEmpty()) {
            tvHint.visibility = View.VISIBLE
            tvHint.text = getString(R.string.empty_hint)
        } else {
            tvHint.visibility = View.GONE
        }
    }

    // ---------- 操作 ----------

    private fun startScan(showToast: Boolean) {
        val raw = etKeyword.text?.toString().orEmpty()
        val kws = raw.split(Regex("[\\s,，;；]+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (kws.isEmpty()) {
            Toast.makeText(this, "先填关键词，例如：iPhone13 256G", Toast.LENGTH_SHORT).show()
            swipe.isRefreshing = false
            return
        }
        store.saveSettings(store.settings().copy(keywords = kws))
        if (store.settings().remoteUrl.isBlank() && store.settings().xianyuCookie.isBlank()) {
            if (showToast) {
                Toast.makeText(this, "提示：未填平台 Cookie，将走 WebView 通道（更慢但更稳）", Toast.LENGTH_LONG).show()
            }
        }
        tvHint.visibility = View.GONE
        RadarService.scanOnce(this)
        updateStatus("扫描中…")
    }

    private fun toggleRadar() {
        val s = store.settings()
        if (s.running) {
            RadarService.stop(this)
            store.saveSettings(s.copy(running = false))
            updateStatus()
            Toast.makeText(this, "雷达已停止", Toast.LENGTH_SHORT).show()
            return
        }

        val kws = etKeyword.text?.toString().orEmpty()
            .split(Regex("[\\s,，;；]+")).map { it.trim() }.filter { it.isNotEmpty() }
        if (kws.isEmpty()) {
            Toast.makeText(this, "先填关键词再开雷达", Toast.LENGTH_SHORT).show()
            return
        }
        store.saveSettings(s.copy(keywords = kws, running = true))
        RadarService.start(this)
        askBatteryWhitelist()
        updateStatus()
        Toast.makeText(this, "雷达已启动，间隔 ${store.settings().normalized().intervalSec}s", Toast.LENGTH_SHORT).show()
    }

    private fun askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val ok = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            if (!ok) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    @SuppressLint("BatteryLife")
    private fun askBatteryWhitelist() {
        val pm = getSystemService(POWER_SERVICE) as? PowerManager ?: return
        if (pm.isIgnoringBatteryOptimizations(packageName)) return
        AlertDialog.Builder(this)
            .setTitle("后台保活")
            .setMessage("国产 ROM 会在熄屏后冻结应用，导致轮询停摆。建议允许后台运行 + 关闭电池优化。")
            .setPositiveButton("去设置") { _, _ ->
                runCatching {
                    startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                    )
                }.onFailure {
                    runCatching { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                }
            }
            .setNegativeButton("稍后", null)
            .show()
    }

    // ---------- 界面刷新 ----------

    private fun onScanDone(e: RadarBus.Event) {
        swipe.isRefreshing = false
        items.clear()
        items.addAll(e.all)
        adapter.submit(items)

        tvHint.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        if (items.isEmpty()) {
            tvHint.text = if (e.errors.isNotEmpty()) {
                "本轮没有命中。最近错误：" + e.errors.first()
            } else {
                getString(R.string.empty_hint)
            }
        }

        val statusText = buildString {
            append("最近扫描 ").append(Notify.fmtTime(e.ts))
            if (e.note.isNotBlank()) append(" · ").append(e.note)
            if (e.errors.isNotEmpty()) append(" · ").append(e.errors.size).append(" 个通道报错（长按查看）")
        }
        updateStatus(statusText)
    }

    private fun updateStatus(statusOverride: String? = null) {
        val s = store.settings()
        val text = statusOverride ?: buildString {
            append(if (s.running) "雷达运行中" else "雷达已停止")
            append(" · 间隔 ").append(s.normalized().intervalSec).append("s")
            append(" · 平台 ").append(s.platforms.joinToString("/") { it.label })
            if (s.remoteUrl.isNotBlank()) append(" · 远程模式")
        }
        tvStatus.text = text
        toolbar.menu.findItem(R.id.action_toggle)?.title =
            if (s.running) getString(R.string.stop_radar) else getString(R.string.start_radar)
    }

    private fun showDetail(l: Listing) {
        val msg = buildString {
            append("平台：").append(l.platform.label).append('\n')
            append("价格：").append(l.priceText()).append('\n')
            if (l.currency != "CNY" && l.priceCny > 0) append("汇率折算：¥%.2f".format(l.priceCny)).append('\n')
            l.titleCn?.let { append("中文：").append(it).append('\n') }
            l.region?.let { append("卖家地区：").append(it).append('\n') }
            l.seller?.let { append("卖家：").append(it).append('\n') }
            if (l.keywordsHit.isNotEmpty()) append("命中词：").append(l.keywordsHit.joinToString("/")).append('\n')
            if (l.isAuction && l.endTime > 0) {
                append("拍卖结束：").append(Notify.fmtTime(l.endTime))
                append("（").append(Notify.fmtLeft(l.endTime)).append("后）").append('\n')
            }
            append("发现时间：").append(Notify.fmtTime(l.foundAt)).append('\n')
            if (l.url.isNotBlank()) append("链接：").append(l.url)
        }

        AlertDialog.Builder(this)
            .setTitle(l.title)
            .setMessage(msg)
            .setPositiveButton(R.string.open_platform) { _, _ ->
                Links.open(this, l.platform, l.itemId, l.url)
            }
            .setNeutralButton(R.string.copy_link) { _, _ ->
                Links.copyLink(this, l.url.ifBlank { Links.detailUrl(l.platform, l.itemId) })
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }

    private fun addReminder(l: Listing) {
        if (!l.isAuction || l.endTime <= 0L) {
            Toast.makeText(this, "这条不是拍卖，长按仅对拍卖有效", Toast.LENGTH_SHORT).show()
            return
        }
        val lead = store.settings().normalized().auctionLeadMin
        Reminders.schedule(this, l, lead)
        Toast.makeText(this, "已加入倒计时提醒（提前 $lead 分钟）", Toast.LENGTH_SHORT).show()
    }

    private fun showLog() {
        val lines = com.yg.goofradar.core.RadarLog.dump()
        val text = if (lines.isEmpty()) "暂无日志" else lines.takeLast(60).joinToString("\n")
        AlertDialog.Builder(this)
            .setTitle("运行日志")
            .setMessage(text)
            .setPositiveButton("知道了", null)
            .show()
    }

    private fun handleIntent(intent: Intent?) {
        val i = intent ?: return
        val id = i.getStringExtra(Keys.EXTRA_ID).orEmpty()
        val p = Platform.of(i.getStringExtra(Keys.EXTRA_PLATFORM)) ?: return
        if (id.isBlank()) return
        val url = i.getStringExtra(Keys.EXTRA_URL).orEmpty()
        Links.open(this, p, id, url)
    }
}
