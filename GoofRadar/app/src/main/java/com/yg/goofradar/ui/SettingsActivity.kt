package com.yg.goofradar.ui

import android.os.Bundle
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import com.yg.goofradar.R
import com.yg.goofradar.data.Store
import com.yg.goofradar.model.Platform
import com.yg.goofradar.service.RadarService

class SettingsActivity : AppCompatActivity() {

    private lateinit var store: Store
    private val switches = LinkedHashMap<Platform, MaterialSwitch>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        store = Store.get(this)

        val s = store.settings().normalized()

        val etKeywords = findViewById<TextInputEditText>(R.id.etKeywords)
        val etExclude = findViewById<TextInputEditText>(R.id.etExclude)
        val etPriceMin = findViewById<TextInputEditText>(R.id.etPriceMin)
        val etPriceMax = findViewById<TextInputEditText>(R.id.etPriceMax)
        val etRegions = findViewById<TextInputEditText>(R.id.etRegions)
        val etInterval = findViewById<TextInputEditText>(R.id.etInterval)
        val etLead = findViewById<TextInputEditText>(R.id.etLead)
        val etCookieXy = findViewById<TextInputEditText>(R.id.etCookieXy)
        val etCookieZz = findViewById<TextInputEditText>(R.id.etCookieZz)
        val etRemote = findViewById<TextInputEditText>(R.id.etRemote)

        val swMustAll = findViewById<MaterialSwitch>(R.id.swMustAll)
        val swNotify = findViewById<MaterialSwitch>(R.id.swNotify)
        val swTranslate = findViewById<MaterialSwitch>(R.id.swTranslate)
        val swFx = findViewById<MaterialSwitch>(R.id.swFx)
        val swAuctionOnly = findViewById<MaterialSwitch>(R.id.swAuctionOnly)

        etKeywords.setText(s.keywords.joinToString("\n"))
        etExclude.setText(s.excludeWords.joinToString("\n"))
        etPriceMin.setText(numText(s.minPrice))
        etPriceMax.setText(numText(s.maxPrice))
        etRegions.setText(s.regions.joinToString(" "))
        etInterval.setText(s.intervalSec.toString())
        etLead.setText(s.auctionLeadMin.toString())
        etCookieXy.setText(s.xianyuCookie)
        etCookieZz.setText(s.zhuanzhuanCookie)
        etRemote.setText(s.remoteUrl)

        swMustAll.isChecked = s.mustAllKeywords
        swNotify.isChecked = s.notifyNew
        swTranslate.isChecked = s.translate
        swFx.isChecked = s.fxConvert
        swAuctionOnly.isChecked = s.auctionOnly

        val box = findViewById<LinearLayout>(R.id.platformBox)
        Platform.all().forEach { p ->
            val sw = MaterialSwitch(this).apply {
                text = p.label
                isChecked = p in s.platforms
                setPadding(0, 10, 0, 10)
            }
            box.addView(sw)
            switches[p] = sw
        }

        findViewById<android.view.View>(R.id.btnSave).setOnClickListener {
            val chosen = switches.filterValues { it.isChecked }.keys
            val updated = s.copy(
                keywords = split(etKeywords.text?.toString()),
                mustAllKeywords = swMustAll.isChecked,
                excludeWords = split(etExclude.text?.toString()),
                minPrice = etPriceMin.text?.toString()?.toDoubleOrNull() ?: 0.0,
                maxPrice = etPriceMax.text?.toString()?.toDoubleOrNull() ?: 0.0,
                regions = split(etRegions.text?.toString()),
                platforms = if (chosen.isEmpty()) s.platforms else chosen,
                intervalSec = etInterval.text?.toString()?.toIntOrNull() ?: s.intervalSec,
                auctionLeadMin = etLead.text?.toString()?.toIntOrNull() ?: s.auctionLeadMin,
                notifyNew = swNotify.isChecked,
                translate = swTranslate.isChecked,
                fxConvert = swFx.isChecked,
                auctionOnly = swAuctionOnly.isChecked,
                xianyuCookie = etCookieXy.text?.toString()?.trim().orEmpty(),
                zhuanzhuanCookie = etCookieZz.text?.toString()?.trim().orEmpty(),
                remoteUrl = etRemote.text?.toString()?.trim().orEmpty()
            ).normalized()

            store.saveSettings(updated)
            store.flush()

            if (updated.running) {
                RadarService.stop(this)
                RadarService.start(this)
            }
            finish()
        }

        findViewById<android.view.View>(R.id.btnCancel).setOnClickListener { finish() }
    }

    private fun split(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(Regex("[\\s,，;；]+")).map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun numText(v: Double): String = when {
        v <= 0.0 -> ""
        v == v.toLong().toDouble() -> v.toLong().toString()
        else -> v.toString()
    }
}
