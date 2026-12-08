package com.coloros.animations.xposed

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import java.util.Locale

class SettingsActivity : AppCompatActivity() {

    private lateinit var prefs: SharedPreferences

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

        bindSwitch(R.id.switchUnlockIcons, "unlock_icons", true)
        bindSwitch(R.id.switchWallpaperZoom, "wallpaper_zoom", true)
        bindSwitch(R.id.switchQuickPanel, "quick_panel", true)
        bindSwitch(R.id.switchHomeScreen, "home_screen", true)
        bindSwitch(R.id.switchAodPower, "aod_power", true)
        bindSwitch(R.id.switchChargingRight, "charging_right", true)

        setupSlider(
            sliderId = R.id.sliderStartScale,
            labelId = R.id.labelStartScale,
            key = "icon_start_scale",
            defaultVal = 1.60f
        ) { String.format(Locale.US, "Unlock Icon Start Scale: %.2fx", it) }

        setupSlider(
            sliderId = R.id.sliderDuration,
            labelId = R.id.labelDuration,
            key = "anim_duration",
            defaultVal = 520f
        ) { "Animation Duration: ${it.toInt()} ms" }

        setupSlider(
            sliderId = R.id.sliderStagger,
            labelId = R.id.labelStagger,
            key = "stagger_delay",
            defaultVal = 28f
        ) { "Top-to-Bottom Row Stagger: ${it.toInt()} ms" }

        setupSlider(
            sliderId = R.id.sliderWallpaperZoom,
            labelId = R.id.labelWallpaperZoom,
            key = "wallpaper_zoom_depth",
            defaultVal = 1.18f
        ) { String.format(Locale.US, "Wallpaper Zoom Depth: %.2fx", it) }
    }

    private fun bindSwitch(id: Int, key: String, defaultVal: Boolean) {
        val sw = findViewById<MaterialSwitch>(id)
        sw.isChecked = prefs.getBoolean(key, defaultVal)
        sw.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean(key, checked).apply()
        }
    }

    private fun setupSlider(
        sliderId: Int,
        labelId: Int,
        key: String,
        defaultVal: Float,
        formatter: (Float) -> String
    ) {
        val slider = findViewById<Slider>(sliderId)
        val label = findViewById<TextView>(labelId)
        val current = prefs.getFloat(key, defaultVal)
        slider.value = current.coerceIn(slider.valueFrom, slider.valueTo)
        label.text = formatter(slider.value)

        slider.addOnChangeListener { _, value, _ ->
            label.text = formatter(value)
            prefs.edit().putFloat(key, value).apply()
        }
    }
}
