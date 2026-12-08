package com.coloros.animations.xposed

import android.animation.ValueAnimator
import android.os.Handler
import android.os.Looper
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

object WallpaperHook {

    private var wallpaperControllerObj: Any? = null
    private var zoomAnimator: ValueAnimator? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    fun initSystemUI(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader
        val wcClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.util.WallpaperController", cl
        ) ?: return

        XposedBridge.hookAllConstructors(wcClass, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                wallpaperControllerObj = param.thisObject
            }
        })
    }

    fun initFramework(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader
        // Hook ImageWallpaper.GLEngine / CanvasEngine zoom scale if needed on AOSP
        val engineClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.wallpapers.ImageWallpaper\$GLEngine", cl
        ) ?: XposedHelpers.findClassIfExists(
            "android.service.wallpaper.WallpaperService\$Engine", cl
        ) ?: return

        XposedBridge.hookAllMethods(engineClass, "onZoomChanged", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!Config.wallpaperZoomEnabled) return
                val rawZoom = param.args.firstOrNull() as? Float ?: return
                // Amplify AOSP zoom curve to match ColorOS depth
                val depthFactor = ((Config.wallpaperZoomDepth - 1.0f) / 0.10f).coerceIn(0.5f, 3.0f)
                param.args[0] = (rawZoom * depthFactor).coerceIn(0f, 1f)
            }
        })
    }

    fun triggerUnlockWallpaperZoom() {
        if (!Config.wallpaperZoomEnabled) return
        val controller = wallpaperControllerObj ?: return

        mainHandler.post {
            zoomAnimator?.cancel()
            val startZoom = ((Config.wallpaperZoomDepth - 1.0f) * 2.5f).coerceIn(0.2f, 1.0f)
            zoomAnimator = ValueAnimator.ofFloat(startZoom, 0f).apply {
                duration = Config.animDurationMs
                interpolator = AnimCurves.WALLPAPER_ZOOM
                addUpdateListener { anim ->
                    val z = anim.animatedValue as Float
                    runCatching {
                        XposedHelpers.callMethod(controller, "setNotificationShadeZoom", z)
                    }.onFailure {
                        runCatching {
                            XposedHelpers.callMethod(controller, "updateZoom", z)
                        }
                    }
                }
                start()
            }
        }
    }

    fun setShadeExpansionZoom(expansion: Float) {
        val controller = wallpaperControllerObj ?: return
        val depth = ((Config.wallpaperZoomDepth - 1.0f) * 2.2f).coerceIn(0.15f, 1.0f)
        runCatching {
            XposedHelpers.callMethod(controller, "setNotificationShadeZoom", expansion * depth)
        }
    }
}
