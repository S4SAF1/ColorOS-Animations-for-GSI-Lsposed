package com.coloros.animations.xposed

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.callbacks.XC_LoadPackage

class MainHook : IXposedHookLoadPackage {

    companion object {
        const val TAG = "ColorOSAnim"
        private val LAUNCHER_PACKAGES = setOf(
            "com.google.android.apps.nexuslauncher",
            "com.android.launcher3",
            "com.android.launcher"
        )
    }

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        when {
            lpparam.packageName == "com.android.systemui" -> {
                XposedBridge.log("$TAG: Hooking SystemUI")
                SystemUIHook.init(lpparam)
                WallpaperHook.initSystemUI(lpparam)
            }
            lpparam.packageName in LAUNCHER_PACKAGES -> {
                XposedBridge.log("$TAG: Hooking Launcher (${lpparam.packageName})")
                LauncherHook.init(lpparam)
            }
            lpparam.packageName == "android" -> {
                XposedBridge.log("$TAG: Hooking system_server wallpaper/transitions")
                WallpaperHook.initFramework(lpparam)
            }
        }
    }
}
