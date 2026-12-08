package com.coloros.animations.xposed

import de.robv.android.xposed.XSharedPreferences

object Config {
    const val PACKAGE_NAME = "com.coloros.animations.xposed"
    const val PREFS_NAME = "coloros_anim_prefs"
    const val ACTION_UNLOCK_ANIM = "com.coloros.animations.xposed.ACTION_UNLOCK_ANIM"
    const val ACTION_TEST_POWER_WAVE = "com.coloros.animations.xposed.ACTION_TEST_POWER_WAVE"
    const val ACTION_TEST_CHARGING_WAVE = "com.coloros.animations.xposed.ACTION_TEST_CHARGING_WAVE"

    private val prefs: XSharedPreferences by lazy {
        XSharedPreferences(PACKAGE_NAME, PREFS_NAME).apply {
            makeWorldReadable()
        }
    }

    fun reload() {
        runCatching { prefs.reload() }
    }

    val unlockIconsEnabled: Boolean
        get() { reload(); return prefs.getBoolean("unlock_icons", true) }

    val wallpaperZoomEnabled: Boolean
        get() { reload(); return prefs.getBoolean("wallpaper_zoom", true) }

    val quickPanelEnabled: Boolean
        get() { reload(); return prefs.getBoolean("quick_panel", true) }

    val homeScreenEnabled: Boolean
        get() { reload(); return prefs.getBoolean("home_screen", true) }

    val aodPowerEnabled: Boolean
        get() { reload(); return prefs.getBoolean("aod_power", true) }

    val chargingRightEnabled: Boolean
        get() { reload(); return prefs.getBoolean("charging_right", true) }

    val iconStartScale: Float
        get() { reload(); return prefs.getFloat("icon_start_scale", 1.60f) }

    val animDurationMs: Long
        get() { reload(); return prefs.getFloat("anim_duration", 520f).toLong() }

    val staggerDelayMs: Long
        get() { reload(); return prefs.getFloat("stagger_delay", 28f).toLong() }

    val wallpaperZoomDepth: Float
        get() { reload(); return prefs.getFloat("wallpaper_zoom_depth", 1.18f) }
}
