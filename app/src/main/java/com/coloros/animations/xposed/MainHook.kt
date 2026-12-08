package com.coloros.animations.xposed

import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodReplacement
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

class MainHook : IXposedHookLoadPackage {

    companion object {
        const val TAG = "ColorOSAnim"
    }

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        when (lpparam.packageName) {
            Config.PACKAGE_NAME -> {
                val settingsClass = XposedHelpers.findClassIfExists(
                    "com.coloros.animations.xposed.SettingsActivity", lpparam.classLoader
                )
                if (settingsClass != null) {
                    XposedHelpers.findAndHookMethod(
                        settingsClass,
                        "isModuleActive",
                        XC_MethodReplacement.returnConstant(true)
                    )
                }
            }
            "com.android.systemui" -> {
                XposedBridge.log("$TAG: Hooking SystemUI")
                SystemUIHook.init(lpparam)
                WallpaperHook.initSystemUI(lpparam)
            }
            "android" -> {
                XposedBridge.log("$TAG: Hooking system_server")
                WallpaperHook.initFramework(lpparam)
            }
            else -> {
                // Hook any launcher in scope that uses Launcher3 base classes
                val hasLauncher3 = XposedHelpers.findClassIfExists(
                    "com.android.launcher3.Launcher", lpparam.classLoader
                ) != null
                if (hasLauncher3) {
                    XposedBridge.log("$TAG: Hooking Launcher (${lpparam.packageName})")
                    LauncherHook.init(lpparam)
                }
            }
        }
    }
}
