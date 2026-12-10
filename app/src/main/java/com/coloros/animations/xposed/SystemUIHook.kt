package com.coloros.animations.xposed

import android.content.Context
import android.content.Intent
import android.graphics.PointF
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.lang.ref.WeakReference
import kotlin.math.hypot

object SystemUIHook {

    private var lastUnlockTime = 0L
    private var lastContextRef: WeakReference<Context>? = null
    private var qsTilesAnimatedThisPull = false

    fun init(lpparam: XC_LoadPackage.LoadPackageParam) {
        hookShadeRoot(lpparam)
        hookKeyguardUnlock(lpparam)
        hookHyperOSQuickSettings(lpparam)
        fixBuiltInPowerButtonRevealOrigin(lpparam)
        fixBuiltInChargingOrigin(lpparam)
    }

    private fun hookShadeRoot(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader
        val candidates = listOf(
            "com.android.systemui.shade.NotificationShadeWindowView",
            "com.android.systemui.statusbar.phone.NotificationShadeWindowView",
            "com.android.systemui.statusbar.phone.StatusBarWindowView"
        )
        candidates.forEach { className ->
            val cls = XposedHelpers.findClassIfExists(className, cl) ?: return@forEach
            XposedBridge.hookAllMethods(cls, "onAttachedToWindow", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val vg = param.thisObject as? ViewGroup ?: return
                    lastContextRef = WeakReference(vg.context)
                }
            })
        }
    }

    /**
     * Maps a physical hardware coordinate from ROTATION_0 (natural landscape)
     * into the current display rotation (0, 90, 180, 270) so the animation
     * always stays locked to the physical button/port when rotating the tablet!
     */
    private fun mapPhysicalPointToCurrentRotation(
        view: View?,
        ctx: Context?,
        nx0: Float,
        ny0: Float,
        w: Float,
        h: Float
    ): PointF {
        val rotation = runCatching {
            view?.display?.rotation
                ?: (ctx?.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)?.defaultDisplay?.rotation
        }.getOrNull() ?: Surface.ROTATION_0

        val (nx, ny) = when (rotation) {
            Surface.ROTATION_90 -> Pair(ny0, 1f - nx0)
            Surface.ROTATION_180 -> Pair(1f - nx0, 1f - ny0)
            Surface.ROTATION_270 -> Pair(1f - ny0, nx0)
            else -> Pair(nx0, ny0)
        }
        return PointF(w * nx, h * ny)
    }

    /**
     * Fixes the device's built-in screen-on AND screen-off power-button LightRevealScrim origin.
     * Natural landscape power button = TOP-RIGHT corner (nx0 = 0.94f, ny0 = 0.0f).
     * Automatically tracks the physical button across 0/90/180/270 degree rotations.
     */
    private fun fixBuiltInPowerButtonRevealOrigin(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader

        val revealClasses = listOf(
            "com.android.systemui.statusbar.PowerButtonReveal",
            "com.android.systemui.statusbar.CircleReveal"
        )
        revealClasses.forEach { clsName ->
            val cls = XposedHelpers.findClassIfExists(clsName, cl) ?: return@forEach
            XposedBridge.hookAllMethods(cls, "setRevealAmountOnScrim", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!Config.aodPowerEnabled) return
                    val scrim = param.args.getOrNull(1) as? View ?: return
                    val w = scrim.width.toFloat()
                    val h = scrim.height.toFloat()
                    if (w <= 0f || h <= 0f) return

                    val pt = mapPhysicalPointToCurrentRotation(scrim, scrim.context, 0.94f, 0.0f, w, h)
                    runCatching { XposedHelpers.setIntField(param.thisObject, "centerX", pt.x.toInt()) }
                    runCatching { XposedHelpers.setIntField(param.thisObject, "centerY", pt.y.toInt()) }
                    runCatching { XposedHelpers.setFloatField(param.thisObject, "powerButtonY", pt.y) }
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!Config.aodPowerEnabled) return
                    val scrim = param.args.getOrNull(1) as? View ?: return
                    val w = scrim.width.toFloat()
                    val h = scrim.height.toFloat()
                    if (w <= 0f || h <= 0f) return

                    val amount = (param.args.getOrNull(0) as? Float) ?: 1f
                    val pt = mapPhysicalPointToCurrentRotation(scrim, scrim.context, 0.94f, 0.0f, w, h)
                    val maxR = hypot(w, h) * 1.08f
                    val r = maxR * amount
                    runCatching {
                        XposedHelpers.callMethod(
                            scrim,
                            "setRevealDimens",
                            pt.x - r, pt.y - r, pt.x + r, pt.y + r
                        )
                    }
                }
            })
        }

        val scrimClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.statusbar.LightRevealScrim", cl
        )
        if (scrimClass != null) {
            XposedBridge.hookAllMethods(scrimClass, "setRevealDimens", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!Config.aodPowerEnabled) return
                    val scrim = param.thisObject as? View ?: return
                    val w = scrim.width.toFloat()
                    val h = scrim.height.toFloat()
                    if (w <= 0f || h <= 0f || param.args.size < 4) return

                    val left = param.args[0] as? Float ?: return
                    val top = param.args[1] as? Float ?: return
                    val right = param.args[2] as? Float ?: return
                    val bottom = param.args[3] as? Float ?: return

                    val radius = ((right - left) * 0.5f).coerceAtLeast(0f)
                    if (radius > 0f && (bottom - top) > 0f) {
                        val pt = mapPhysicalPointToCurrentRotation(scrim, scrim.context, 0.94f, 0.0f, w, h)
                        param.args[0] = pt.x - radius
                        param.args[1] = pt.y - radius
                        param.args[2] = pt.x + radius
                        param.args[3] = pt.y + radius
                    }
                }
            })
        }
    }

    /**
     * Fixes the device's built-in charging animation origin (which is flipped on landscape tablets).
     * Natural landscape charging port = RIGHT edge center (nx0 = 1.0f, ny0 = 0.5f).
     * Automatically tracks the physical port across 0/90/180/270 degree rotations.
     */
    private fun fixBuiltInChargingOrigin(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader

        val rippleClasses = listOf(
            "com.android.systemui.surfaceeffects.ripple.RippleView",
            "com.android.systemui.statusbar.charging.ChargingRippleView"
        )
        rippleClasses.forEach { clsName ->
            val rippleViewClass = XposedHelpers.findClassIfExists(clsName, cl) ?: return@forEach

            XposedBridge.hookAllMethods(rippleViewClass, "setOrigin", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!Config.chargingRightEnabled) return
                    val view = param.thisObject as? View ?: return
                    val w = if (view.width > 0) view.width.toFloat() else view.resources.displayMetrics.widthPixels.toFloat()
                    val h = if (view.height > 0) view.height.toFloat() else view.resources.displayMetrics.heightPixels.toFloat()

                    val pt = mapPhysicalPointToCurrentRotation(view, view.context, 1.0f, 0.5f, w, h)
                    if (param.args.size == 1 && param.args[0] is PointF) {
                        param.args[0] = pt
                    } else if (param.args.size >= 2 && param.args[0] is Float && param.args[1] is Float) {
                        param.args[0] = pt.x
                        param.args[1] = pt.y
                    }
                }
            })
        }

        val shaderClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.surfaceeffects.ripple.RippleShader", cl
        )
        if (shaderClass != null) {
            XposedBridge.hookAllMethods(shaderClass, "setCenter", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!Config.chargingRightEnabled) return
                    val ctx = lastContextRef?.get() ?: return
                    val dm = ctx.resources.displayMetrics
                    val pt = mapPhysicalPointToCurrentRotation(
                        null, ctx, 1.0f, 0.5f, dm.widthPixels.toFloat(), dm.heightPixels.toFloat()
                    )
                    if (param.args.size >= 2 && param.args[0] is Float && param.args[1] is Float) {
                        param.args[0] = pt.x
                        param.args[1] = pt.y
                    }
                }
            })
        }

        val ctrlClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.statusbar.charging.WiredChargingRippleController", cl
        )
        if (ctrlClass != null) {
            XposedBridge.hookAllMethods(ctrlClass, "updateRippleSize", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!Config.chargingRightEnabled) return
                    val rippleView = runCatching {
                        XposedHelpers.getObjectField(param.thisObject, "rippleView") as? View
                    }.getOrNull() ?: return
                    val w = if (rippleView.width > 0) rippleView.width.toFloat() else rippleView.resources.displayMetrics.widthPixels.toFloat()
                    val h = if (rippleView.height > 0) rippleView.height.toFloat() else rippleView.resources.displayMetrics.heightPixels.toFloat()
                    val pt = mapPhysicalPointToCurrentRotation(rippleView, rippleView.context, 1.0f, 0.5f, w, h)
                    runCatching {
                        XposedHelpers.callMethod(rippleView, "setOrigin", pt)
                    }
                }
            })
        }
    }

    private fun hookKeyguardUnlock(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader

        val mediatorClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.keyguard.KeyguardViewMediator", cl
        )
        if (mediatorClass != null) {
            XposedBridge.hookAllMethods(mediatorClass, "handleStartKeyguardExitAnimation", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val context = runCatching {
                        XposedHelpers.getObjectField(param.thisObject, "mContext") as? Context
                    }.getOrNull() ?: return
                    notifyUnlock(context)
                }
            })
        }

        val unlockAnimClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.keyguard.KeyguardUnlockAnimationController", cl
        )
        if (unlockAnimClass != null) {
            XposedBridge.hookAllMethods(unlockAnimClass, "notifyStartedUnlockAnimation", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val context = runCatching {
                        XposedHelpers.getObjectField(param.thisObject, "context") as? Context
                    }.getOrNull() ?: return
                    notifyUnlock(context)
                }
            })
        }
    }

    private fun notifyUnlock(context: Context) {
        val now = System.currentTimeMillis()
        if (now - lastUnlockTime < 600L) return
        lastUnlockTime = now

        if (Config.unlockIconsEnabled) {
            runCatching {
                context.sendBroadcast(Intent(Config.ACTION_UNLOCK_ANIM))
            }
        }
        WallpaperHook.triggerUnlockWallpaperZoom()
    }

    private fun hookHyperOSQuickSettings(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader

        val qsClasses = listOf(
            "com.android.systemui.qs.QSFragment",
            "com.android.systemui.qs.QSImpl",
            "com.android.systemui.shade.QuickSettingsControllerImpl"
        )
        qsClasses.forEach { clsName ->
            val cls = XposedHelpers.findClassIfExists(clsName, cl) ?: return@forEach

            listOf("setQsExpansion", "setExpansionHeight").forEach { methodName ->
                XposedBridge.hookAllMethods(cls, methodName, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!Config.quickPanelEnabled) return
                        val rawExp = (param.args.firstOrNull() as? Float) ?: return
                        val expansion = if (rawExp > 1.5f) {
                            (rawExp / 800f).coerceIn(0f, 1f)
                        } else {
                            rawExp.coerceIn(0f, 1f)
                        }

                        val rootView = runCatching {
                            XposedHelpers.callMethod(param.thisObject, "getView") as? ViewGroup
                        }.getOrNull() ?: runCatching {
                            XposedHelpers.getObjectField(param.thisObject, "mQs")
                                ?.let { XposedHelpers.callMethod(it, "getView") as? ViewGroup }
                        }.getOrNull() ?: return

                        applyTopLeftQsScale(rootView, expansion)

                        if (expansion > 0.08f && !qsTilesAnimatedThisPull) {
                            qsTilesAnimatedThisPull = true
                            animateQsTilesFromTopLeft(rootView)
                        } else if (expansion <= 0.02f) {
                            qsTilesAnimatedThisPull = false
                        }
                    }
                })
            }
        }

        val qsContainerClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.qs.QSContainerImpl", cl
        )
        if (qsContainerClass != null) {
            XposedBridge.hookAllMethods(qsContainerClass, "setExpansion", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!Config.quickPanelEnabled) return
                    val container = param.thisObject as? ViewGroup ?: return
                    val expansion = (param.args.firstOrNull() as? Float) ?: return
                    applyTopLeftQsScale(container, expansion)
                }
            })
        }

        val tileViewClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.qs.tileimpl.QSTileViewImpl", cl
        )
        if (tileViewClass != null) {
            XposedBridge.hookAllMethods(tileViewClass, "setPressed", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!Config.quickPanelEnabled) return
                    val view = param.thisObject as? View ?: return
                    val pressed = param.args.firstOrNull() as? Boolean ?: return
                    AnimCurves.animateViewPress(view, pressed)
                }
            })
        }
    }

    private fun applyTopLeftQsScale(container: ViewGroup, expansion: Float) {
        val clamped = expansion.coerceIn(0f, 1f)
        val eased = AnimCurves.HYPEROS_QS_SPRING.getInterpolation(clamped)
        val scale = 0.85f + 0.15f * eased
        container.pivotX = 0f
        container.pivotY = 0f
        container.scaleX = scale
        container.scaleY = scale
        container.translationX = -36f * (1f - eased)
        container.translationY = -28f * (1f - eased)
        container.alpha = (0.30f + 0.70f * clamped).coerceIn(0f, 1f)

        if (Config.wallpaperZoomEnabled) {
            WallpaperHook.setShadeExpansionZoom(clamped)
        }
    }

    private fun animateQsTilesFromTopLeft(root: ViewGroup) {
        val tiles = mutableListOf<View>()
        collectTiles(root, tiles)
        if (tiles.isEmpty()) return

        val loc = IntArray(2)
        val sorted = tiles.map { v ->
            v.getLocationOnScreen(loc)
            val dist = hypot(loc[0].toDouble(), loc[1].toDouble())
            Pair(v, dist)
        }.sortedBy { it.second }

        sorted.forEachIndexed { index, (tile, _) ->
            val delay = (index * 18L).coerceAtMost(220L)
            tile.animate().cancel()
            tile.pivotX = 0f
            tile.pivotY = 0f
            tile.scaleX = 0.80f
            tile.scaleY = 0.80f
            tile.translationX = -30f
            tile.translationY = -30f
            tile.alpha = 0f
            tile.animate()
                .scaleX(1.0f)
                .scaleY(1.0f)
                .translationX(0f)
                .translationY(0f)
                .alpha(1f)
                .setStartDelay(delay)
                .setDuration(400L)
                .setInterpolator(AnimCurves.HYPEROS_QS_SPRING)
                .start()
        }
    }

    private fun collectTiles(group: ViewGroup, out: MutableList<View>) {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            val name = child.javaClass.simpleName
            if (name.contains("QSTileView") || name.contains("TileView")) {
                out.add(child)
            } else if (child is ViewGroup) {
                collectTiles(child, out)
            }
        }
    }
}
