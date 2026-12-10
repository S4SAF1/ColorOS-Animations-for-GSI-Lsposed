package com.coloros.animations.xposed

import android.animation.AnimatorSet
import android.app.Activity
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.lang.ref.WeakReference

object LauncherHook {

    private var launcherRef: WeakReference<Activity>? = null
    private var receiverRegistered = false
    private var wasLocked = false
    private var lastAnimTime = 0L

    fun init(lpparam: XC_LoadPackage.LoadPackageParam) {
        val cl = lpparam.classLoader

        val launcherClass = XposedHelpers.findClassIfExists(
            "com.android.launcher3.Launcher", cl
        ) ?: return

        XposedBridge.hookAllMethods(launcherClass, "onCreate", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                launcherRef = WeakReference(activity)
                registerUnlockReceiver(activity)
            }
        })

        XposedBridge.hookAllMethods(launcherClass, "onPause", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                val pm = activity.getSystemService(Context.POWER_SERVICE) as? PowerManager
                val km = activity.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                if (pm?.isInteractive == false || km?.isKeyguardLocked == true) {
                    wasLocked = true
                }
            }
        })

        XposedBridge.hookAllMethods(launcherClass, "onResume", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                launcherRef = WeakReference(activity)
                registerUnlockReceiver(activity)
                checkAndTriggerUnlock(activity)
            }
        })

        XposedBridge.hookAllMethods(launcherClass, "onWindowFocusChanged", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val hasFocus = param.args.firstOrNull() as? Boolean ?: return
                val activity = param.thisObject as? Activity ?: return
                if (!hasFocus) {
                    val pm = activity.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    val km = activity.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                    if (pm?.isInteractive == false || km?.isKeyguardLocked == true) {
                        wasLocked = true
                    }
                    return
                }
                checkAndTriggerUnlock(activity)
            }
        })

        val bubbleClass = XposedHelpers.findClassIfExists(
            "com.android.launcher3.BubbleTextView", cl
        )
        if (bubbleClass != null) {
            XposedBridge.hookAllMethods(bubbleClass, "setPressed", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!Config.homeScreenEnabled) return
                    val view = param.thisObject as? View ?: return
                    val pressed = param.args.firstOrNull() as? Boolean ?: return
                    AnimCurves.animateViewPress(view, pressed)
                }
            })
        }

        val transitionClass = XposedHelpers.findClassIfExists(
            "com.android.launcher3.QuickstepTransitionManager", cl
        )
        if (transitionClass != null) {
            XposedBridge.hookAllMethods(transitionClass, "getUnlockWindowAnimator", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!Config.unlockIconsEnabled) return
                    val activity = launcherRef?.get() ?: return
                    wasLocked = false
                    activity.window.decorView.post {
                        runSmoothColorOSUnlockCascade(activity)
                    }
                }
            })

            XposedBridge.hookAllMethods(transitionClass, "getOpeningWindowAnimators", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!Config.homeScreenEnabled) return
                    val anim = param.result as? AnimatorSet ?: return
                    anim.interpolator = AnimCurves.COLOROS_APP_LAUNCH
                    anim.duration = (Config.animDurationMs * 0.85f).toLong().coerceIn(320L, 540L)
                }
            })

            XposedBridge.hookAllMethods(transitionClass, "getClosingWindowAnimators", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!Config.homeScreenEnabled) return
                    val anim = param.result as? AnimatorSet ?: return
                    anim.interpolator = AnimCurves.COLOROS_DECEL
                    anim.duration = (Config.animDurationMs * 0.80f).toLong().coerceIn(300L, 480L)
                }
            })
        }

        val folderClass = XposedHelpers.findClassIfExists(
            "com.android.launcher3.folder.Folder", cl
        )
        if (folderClass != null) {
            XposedBridge.hookAllMethods(folderClass, "animateOpen", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!Config.homeScreenEnabled) return
                    val folderView = param.thisObject as? View ?: return
                    folderView.animate().cancel()
                    folderView.scaleX = 0.86f
                    folderView.scaleY = 0.86f
                    folderView.alpha = 0f
                    folderView.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .alpha(1.0f)
                        .setDuration(360L)
                        .setInterpolator(AnimCurves.COLOROS_SPRING)
                        .start()
                }
            })
        }
    }

    private fun checkAndTriggerUnlock(activity: Activity) {
        if (!Config.unlockIconsEnabled || !wasLocked) return
        val km = activity.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km?.isKeyguardLocked == true) return

        wasLocked = false
        activity.window.decorView.post {
            runSmoothColorOSUnlockCascade(activity)
        }
    }

    private fun registerUnlockReceiver(activity: Activity) {
        if (receiverRegistered) return
        receiverRegistered = true

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                when (action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        wasLocked = true
                    }
                    Config.ACTION_UNLOCK_ANIM, Intent.ACTION_USER_PRESENT -> {
                        if (!Config.unlockIconsEnabled) return
                        val act = launcherRef?.get() ?: return
                        val km = act.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
                        if (km?.isKeyguardLocked == true) {
                            wasLocked = true
                            return
                        }
                        wasLocked = false
                        act.window.decorView.post { runSmoothColorOSUnlockCascade(act) }
                    }
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(Config.ACTION_UNLOCK_ANIM)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        val appCtx = activity.applicationContext ?: activity
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appCtx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            appCtx.registerReceiver(receiver, filter)
        }
    }

    private fun runSmoothColorOSUnlockCascade(activity: Activity) {
        val now = System.currentTimeMillis()
        if (now - lastAnimTime < 500L) return
        lastAnimTime = now

        val workspaceItems = mutableListOf<View>()
        val hotseatItems = mutableListOf<View>()

        val workspace = runCatching {
            XposedHelpers.callMethod(activity, "getWorkspace") as? ViewGroup
        }.getOrNull()
        if (workspace != null) {
            val currentPageIdx = runCatching {
                XposedHelpers.callMethod(workspace, "getCurrentPage") as? Int
            }.getOrNull() ?: 0
            (workspace.getChildAt(currentPageIdx) as? ViewGroup)?.let { collectHomeItems(it, workspaceItems) }
        }

        val hotseat = runCatching {
            XposedHelpers.callMethod(activity, "getHotseat") as? ViewGroup
        }.getOrNull()
        if (hotseat != null) {
            collectHomeItems(hotseat, hotseatItems)
        }

        if (workspaceItems.isEmpty() && hotseatItems.isEmpty()) {
            val decor = activity.window?.decorView as? ViewGroup
            if (decor != null) collectHomeItems(decor, workspaceItems)
        }

        if (workspaceItems.isEmpty() && hotseatItems.isEmpty()) return

        val density = activity.resources.displayMetrics.density
        val startScale = Config.iconStartScale
        val durationMs = Config.animDurationMs
        val staggerMs = Config.staggerDelayMs

        val loc = IntArray(2)
        val sorted = workspaceItems.map { view ->
            view.getLocationOnScreen(loc)
            Triple(view, loc[1], loc[0])
        }.sortedWith(compareBy({ it.second }, { it.third }))

        var currentRowY = Int.MIN_VALUE
        var rowIndex = -1
        val rowThresholdPx = (24f * density).toInt()

        sorted.forEach { (view, screenY, _) ->
            if (currentRowY == Int.MIN_VALUE || kotlin.math.abs(screenY - currentRowY) > rowThresholdPx) {
                currentRowY = screenY
                rowIndex++
            }
            val delay = (rowIndex * staggerMs).coerceAtMost(320L)
            val dropDistance = (-68f * density) - (rowIndex * 14f * density)

            AnimCurves.animateIconFlyIn(
                view = view,
                startScale = startScale,
                startTranslationY = dropDistance,
                durationMs = durationMs,
                delayMs = delay
            )
        }

        val dockDelay = ((rowIndex + 1) * staggerMs).coerceAtMost(340L)
        hotseatItems.forEach { view ->
            AnimCurves.animateIconFlyIn(
                view = view,
                startScale = 1.15f,
                startTranslationY = 48f * density,
                durationMs = durationMs,
                delayMs = dockDelay
            )
        }
    }

    private fun collectHomeItems(group: ViewGroup, out: MutableList<View>) {
        val parentIsCellContainer = group.javaClass.simpleName.contains("ShortcutAndWidgetContainer")
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            val name = child.javaClass.simpleName
            val isHomeItem = (parentIsCellContainer && child.visibility == View.VISIBLE) ||
                name.contains("BubbleTextView") ||
                name.contains("PredictedAppIcon") ||
                name.contains("FolderIcon") ||
                name.contains("AppWidgetHostView") ||
                (child is TextView && child.compoundDrawables.any { it != null })

            when {
                isHomeItem && child.visibility == View.VISIBLE -> out.add(child)
                child is ViewGroup -> collectHomeItems(child, out)
            }
        }
    }
}
