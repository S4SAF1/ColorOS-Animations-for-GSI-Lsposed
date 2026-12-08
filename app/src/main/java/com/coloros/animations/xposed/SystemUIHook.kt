package com.coloros.animations.xposed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PointF
import android.os.Build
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
    private var testReceiverRegistered = false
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
                    shadeRootRef = WeakReference(vg)
                    registerSystemUITestReceiver(vg.context)
                }
            })
        }
    }

    private fun registerSystemUITestReceiver(context: Context) {
        if (testReceiverRegistered) return
        testReceiverRegistered = true
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    Config.ACTION_TEST_POWER_WAVE ->
                        triggerEdgeOverlay(EdgeEnergyOverlayView.EffectType.POWER_TOP_LEFT)
                    Config.ACTION_TEST_CHARGING_WAVE ->
                        triggerEdgeOverlay(EdgeEnergyOverlayView.EffectType.CHARGING_RIGHT)
                    Intent.ACTION_SCREEN_ON -> {
                        if (Config.aodPowerEnabled) {
                            triggerEdgeOverlay(EdgeEnergyOverlayView.EffectType.POWER_TOP_LEFT)
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Config.ACTION_TEST_POWER_WAVE)
            addAction(Config.ACTION_TEST_CHARGING_WAVE)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            val appCtx = context.applicationContext ?: context
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appCtx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                appCtx.registerReceiver(receiver, filter)
            }
        }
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
                    applyTopLeftQsScale(container, expansion)
                }
            })
        }

        val qsClasses = listOf(
            "com.android.systemui.qs.QSFragment",
            "com.android.systemui.qs.QSImpl"
        )
        qsClasses.forEach { clsName ->
            val qsImplClass = XposedHelpers.findClassIfExists(clsName, cl) ?: return@forEach

            XposedBridge.hookAllMethods(qsImplClass, "setQsExpansion", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!Config.quickPanelEnabled) return
                    val expansion = (param.args.firstOrNull() as? Float) ?: return
                    val rootView = runCatching {
                        XposedHelpers.callMethod(param.thisObject, "getView") as? ViewGroup
                    }.getOrNull() ?: return
                    applyTopLeftQsScale(rootView, expansion)
                }
            })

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

    private fun applyTopLeftQsScale(container: ViewGroup, expansion: Float) {
        val clamped = expansion.coerceIn(0f, 1f)
        val eased = AnimCurves.HYPEROS_QS_SPRING.getInterpolation(clamped)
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
        }
    }

    private fun hookRightSideCharging(lpparam: XC_LoadPackage.LoadPackageParam) {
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
                    if (view.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) return
                    if (view.width <= 0 || view.height <= 0) return

                    if (param.args.size == 1 && param.args[0] is PointF) {
                        param.args[0] = PointF(view.width.toFloat(), view.height * 0.5f)
                    } else if (param.args.size >= 2 && param.args[0] is Float && param.args[1] is Float) {
                        param.args[0] = view.width.toFloat()
                        param.args[1] = view.height * 0.5f
                    }
                }
            })
        }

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
