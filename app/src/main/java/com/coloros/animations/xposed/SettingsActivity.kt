package com.coloros.animations.xposed

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import java.util.Locale

class SettingsActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences

    fun isModuleActive(): Boolean = false

    @SuppressLint("WorldReadableFiles")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        prefs = try {
            @Suppress("DEPRECATION")
            getSharedPreferences(Config.PREFS_NAME, Context.MODE_WORLD_READABLE)
        } catch (_: SecurityException) {
            getSharedPreferences(Config.PREFS_NAME, Context.MODE_PRIVATE)
        }

        val tvStatus = findViewById<TextView>(R.id.tvModuleStatus)
        if (isModuleActive()) {
            tvStatus.text = "Status: Active in LSPosed"
            tvStatus.setTextColor(0xFF2E7D32.toInt())
        } else {
            tvStatus.text = "Status: Not Active (enable in LSPosed & reboot)"
            tvStatus.setTextColor(0xFFC62828.toInt())
        }

        bindSwitch(R.id.switchUnlockIcons, "unlock_icons", true)
        bindSwitch(R.id.switchWallpaperZoom, "wallpaper_zoom", true)
        bindSwitch(R.id.switchQuickPanel, "quick_panel", true)
        bindSwitch(R.id.switchHomeScreen, "home_screen", true)
        bindSwitch(R.id.switchAodPower, "aod_power", true)
        bindSwitch(R.id.switchChargingRight, "charging_right", true)

        setupSeekBar(
            seekId = R.id.seekStartScale,
            labelId = R.id.labelStartScale,
            key = "icon_start_scale",
            defaultVal = 1.38f,
            minVal = 1.15f,
            step = 0.05f
        ) { String.format(Locale.US, "Unlock Icon Start Scale: %.2fx", it) }

        setupSeekBar(
            seekId = R.id.seekDuration,
            labelId = R.id.labelDuration,
            key = "anim_duration",
            defaultVal = 560f,
            minVal = 250f,
            step = 10f
        ) { "Animation Duration: ${it.toInt()} ms" }

        setupSeekBar(
            seekId = R.id.seekStagger,
            labelId = R.id.labelStagger,
            key = "stagger_delay",
            defaultVal = 32f,
            minVal = 10f,
            step = 2f
        ) { "Top-to-Bottom Row Stagger: ${it.toInt()} ms" }

        setupSeekBar(
            seekId = R.id.seekWallpaperZoom,
            labelId = R.id.labelWallpaperZoom,
            key = "wallpaper_zoom_depth",
            defaultVal = 1.18f,
            minVal = 1.04f,
            step = 0.02f
        ) { String.format(Locale.US, "Wallpaper Zoom Depth: %.2fx", it) }
    }

    private fun bindSwitch(id: Int, key: String, defaultVal: Boolean) {
        val sw = findViewById<SwitchCompat>(id)
        sw.isChecked = prefs.getBoolean(key, defaultVal)
        sw.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean(key, checked).apply()
        }
    }

    private fun setupSeekBar(
        seekId: Int,
        labelId: Int,
        key: String,
        defaultVal: Float,
        minVal: Float,
        step: Float,
        formatter: (Float) -> String
    ) {
        val seek = findViewById<SeekBar>(seekId)
        val label = findViewById<TextView>(labelId)
        val current = prefs.getFloat(key, defaultVal)
        val initialProgress = ((current - minVal) / step).toInt().coerceIn(0, seek.max)
        seek.progress = initialProgress
        label.text = formatter(minVal + initialProgress * step)

        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val value = minVal + progress * step
                label.text = formatter(value)
                if (fromUser) {
                    prefs.edit().putFloat(key, value).apply()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
    }
}
