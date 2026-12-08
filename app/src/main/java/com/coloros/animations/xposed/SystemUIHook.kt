package com.coloros.animations.xposed

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.lang.ref.WeakReference
import kotlin.math.hypot

object SystemUIHook {

    private var lastUnlockTime = 0L
    private var lastChargeTriggerTime = 0L
    private var wasPluggedIn = false
    private var shadeRootRef: WeakReference<ViewGroup>? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    fun init(lpparam: XC_LoadPackage.LoadPackageParam) {
        hookShadeRoot(lpparam)
        hookKeyguardUnlock(lpparam)
        hookHyperOSQuickSettings(lpparam)
        hookAodPowerButton(lpparam)
        hookRightSideCharging(lpparam)
    }

    private fun hookShadeRoot(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader
        val shadeWindowClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.shade.NotificationShadeWindowView", cl
        ) ?: return

        XposedBridge.hookAllMethods(shadeWindowClass, "onAttachedToWindow", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val vg = param.thisObject as? ViewGroup ?: return
                shadeRootRef = WeakReference(vg)
            }
        })
    }

    private fun triggerEdgeOverlay(type: EdgeEnergyOverlayView.EffectType) {
        val root = shadeRootRef?.get() ?: return
        mainHandler.post {
            val overlay = EdgeEnergyOverlayView.attachOrGet(root)
            overlay.bringToFront()
            overlay.trigger(type)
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

    /**
     * HyperOS-style Quick Panel expanding from the TOP-LEFT corner,
     * with diagonal top-left -> bottom-right staggered tile cascade.
     */
    private fun hookHyperOSQuickSettings(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader

        val qsContainerClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.qs.QSContainerImpl", cl
        )
        if (qsContainerClass != null) {
            XposedBridge.hookAllMethods(qsContainerClass, "setExpansion", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!Config.quickPanelEnabled) return
                    val container = param.thisObject as? ViewGroup ?: return
                    val expansion = (param.args.firstOrNull() as? Float) ?: return

                    val clamped = expansion.coerceIn(0f, 1f)
                    val eased = AnimCurves.HYPEROS_QS_SPRING.getInterpolation(clamped)

                    // HyperOS top-left origin expansion
                    val scale = 0.86f + 0.14f * eased
                    container.pivotX = 0f
                    container.pivotY = 0f
                    container.scaleX = scale
                    container.scaleY = scale
                    container.translationX = -32f * (1f - eased)
                    container.translationY = -24f * (1f - eased)
                    container.alpha = (0.35f + 0.65f * clamped).coerceIn(0f, 1f)

                    if (Config.wallpaperZoomEnabled) {
                        WallpaperHook.setShadeExpansionZoom(clamped)
                    }
                }
            })
        }

        val qsImplClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.qs.QSFragment", cl
        ) ?: XposedHelpers.findClassIfExists(
            "com.android.systemui.qs.QSImpl", cl
        )
        if (qsImplClass != null) {
            XposedBridge.hookAllMethods(qsImplClass, "setExpanded", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!Config.quickPanelEnabled) return
                    val expanded = param.args.firstOrNull() as? Boolean ?: return
                    if (!expanded) return

                    val rootView = runCatching {
                        XposedHelpers.callMethod(param.thisObject, "getView") as? ViewGroup
                    }.getOrNull() ?: return

                    animateQsTilesFromTopLeft(rootView)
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

    private fun animateQsTilesFromTopLeft(root: ViewGroup) {
        val tiles = mutableListOf<View>()
        collectTiles(root, tiles)
        if (tiles.isEmpty()) return

        // Sort by Euclidean distance from TOP-LEFT (0, 0) for HyperOS diagonal wave
        val loc = IntArray(2)
        val sorted = tiles.map { v ->
            v.getLocationOnScreen(loc)
            val dist = hypot(loc[0].toDouble(), loc[1].toDouble())
            Pair(v, dist)
        }.sortedBy { it.second }

        sorted.forEachIndexed { index, (tile, _) ->
            val delay = (index * 16L).coerceAtMost(200L)
            tile.animate().cancel()
            tile.pivotX = 0f
            tile.pivotY = 0f
            tile.scaleX = 0.82f
            tile.scaleY = 0.82f
            tile.translationX = -28f
            tile.translationY = -28f
            tile.alpha = 0f
            tile.animate()
                .scaleX(1.0f)
                .scaleY(1.0f)
                .translationX(0f)
                .translationY(0f)
                .alpha(1f)
                .setStartDelay(delay)
                .setDuration(380L)
                .setInterpolator(AnimCurves.HYPEROS_QS_SPRING)
                .start()
        }
    }

    private fun collectTiles(group: ViewGroup, out: MutableList<View>) {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            val name = child.javaClass.simpleName
            if (name.contains("QSTileView")) {
                out.add(child)
            } else if (child is ViewGroup) {
                collectTiles(child, out)
            }
        }
    }

    /**
     * AOD / Screen wake & sleep power button wave from the TOP-LEFT corner.
     */
    private fun hookAodPowerButton(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader

        val mediatorClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.keyguard.KeyguardViewMediator", cl
        )
        if (mediatorClass != null) {
            XposedBridge.hookAllMethods(mediatorClass, "onStartedWakingUp", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (Config.aodPowerEnabled) {
                        triggerEdgeOverlay(EdgeEnergyOverlayView.EffectType.POWER_TOP_LEFT)
                    }
                }
            })
            XposedBridge.hookAllMethods(mediatorClass, "onStartedGoingToSleep", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (Config.aodPowerEnabled) {
                        triggerEdgeOverlay(EdgeEnergyOverlayView.EffectType.POWER_TOP_LEFT)
                    }
                }
            })
        }

        // Also hook DozeTriggers#onWakeUp / ScreenOffAnimationController for AOD power press
        val dozeClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.doze.DozeTriggers", cl
        )
        if (dozeClass != null) {
            XposedBridge.hookAllMethods(dozeClass, "onPowerSaveChanged", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (Config.aodPowerEnabled) {
                        triggerEdgeOverlay(EdgeEnergyOverlayView.EffectType.POWER_TOP_LEFT)
                    }
                }
            })
        }
    }

    /**
     * Moves AOSP's bottom-center charging ripple to the RIGHT side in landscape mode,
     * and plays a right-side energy wave when the charger is connected.
     */
    private fun hookRightSideCharging(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader

        // 1. Relocate AOSP WiredChargingRippleController / ChargingRippleView origin to right-center
        val rippleViewClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.surfaceeffects.ripple.RippleView", cl
        ) ?: XposedHelpers.findClassIfExists(
            "com.android.systemui.statusbar.charging.ChargingRippleView", cl
        )
        if (rippleViewClass != null) {
            XposedBridge.hookAllMethods(rippleViewClass, "setOrigin", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!Config.chargingRightEnabled) return
                    val view = param.thisObject as? View ?: return
                    if (view.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) return
                    if (view.width <= 0 || view.height <= 0) return

                    // Override (x, y) or PointF origin to right-center edge
                    if (param.args.size == 1 && param.args[0] is PointF) {
                        param.args[0] = PointF(view.width.toFloat(), view.height * 0.5f)
                    } else if (param.args.size >= 2 && param.args[0] is Float && param.args[1] is Float) {
                        param.args[0] = view.width.toFloat()
                        param.args[1] = view.height * 0.5f
                    }
                }
            })
        }

        // 2. Also trigger our custom right-side charging energy wave on plug-in
        val batteryCtrlClass = XposedHelpers.findClassIfExists(
            "com.android.systemui.statusbar.policy.BatteryControllerImpl", cl
        )
        if (batteryCtrlClass != null) {
            XposedBridge.hookAllMethods(batteryCtrlClass, "onReceive", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!Config.chargingRightEnabled) return
                    val intent = param.args.getOrNull(1) as? Intent ?: return
                    if (intent.action != Intent.ACTION_BATTERY_CHANGED) return

                    val plugged = intent.getIntExtra("plugged", 0) != 0
                    if (plugged && !wasPluggedIn) {
                        val now = System.currentTimeMillis()
                        if (now - lastChargeTriggerTime > 1200L) {
                            lastChargeTriggerTime = now
                            triggerEdgeOverlay(EdgeEnergyOverlayView.EffectType.CHARGING_RIGHT)
                        }
                    }
                    wasPluggedIn = plugged
                }
            })
        }
    }
}
