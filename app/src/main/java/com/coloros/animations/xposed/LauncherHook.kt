package com.coloros.animations.xposed

import android.animation.AnimatorSet
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.view.View
import android.view.ViewGroup
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.lang.ref.WeakReference

object LauncherHook {

    private var launcherRef: WeakReference<Activity>? = null
    private var receiverRegistered = false
    private var pendingUnlockAnim = false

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

        XposedBridge.hookAllMethods(launcherClass, "onResume", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                launcherRef = WeakReference(activity)
                if (pendingUnlockAnim && Config.unlockIconsEnabled) {
                    pendingUnlockAnim = false
                    activity.window.decorView.post {
                        runTopToBottomIconFlyIn(activity)
                    }
                }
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
                    activity.window.decorView.post {
                        runTopToBottomIconFlyIn(activity)
                    }
                }
            })

            XposedBridge.hookAllMethods(transitionClass, "getOpeningWindowAnimators", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!Config.homeScreenEnabled) return
                    val anim = param.result as? AnimatorSet ?: return
                    anim.interpolator = AnimCurves.COLOROS_APP_LAUNCH
                    anim.duration = (Config.animDurationMs * 0.85f).toLong().coerceIn(320L, 520L)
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
                    folderView.scaleX = 0.88f
                    folderView.scaleY = 0.88f
                    folderView.alpha = 0f
                    folderView.animate()
                        .scaleX(1.0f)
                        .scaleY(1.0f)
                        .alpha(1.0f)
                        .setDuration(340L)
                        .setInterpolator(AnimCurves.COLOROS_SPRING)
                        .start()
                }
            })
        }
    }

    private fun registerUnlockReceiver(activity: Activity) {
        if (receiverRegistered) return
        receiverRegistered = true

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                if (action != Config.ACTION_UNLOCK_ANIM && action != Intent.ACTION_USER_PRESENT) return
                if (!Config.unlockIconsEnabled) return
                val act = launcherRef?.get() ?: return
                if (act.hasWindowFocus()) {
                    act.window.decorView.post { runTopToBottomIconFlyIn(act) }
                } else {
                    pendingUnlockAnim = true
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(Config.ACTION_UNLOCK_ANIM)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        val appCtx = activity.applicationContext ?: activity
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appCtx.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            appCtx.registerReceiver(receiver, filter)
        }
    }

    private fun runTopToBottomIconFlyIn(activity: Activity) {
        val workspace = runCatching {
            XposedHelpers.callMethod(activity, "getWorkspace") as? ViewGroup
        }.getOrNull() ?: return

        val currentPageIdx = runCatching {
            XposedHelpers.callMethod(workspace, "getCurrentPage") as? Int
        }.getOrNull() ?: 0

        val currentPage = workspace.getChildAt(currentPageIdx) as? ViewGroup ?: return
        val items = mutableListOf<View>()
        collectHomeItems(currentPage, items)

        val hotseat = runCatching {
            XposedHelpers.callMethod(activity, "getHotseat") as? ViewGroup
        }.getOrNull()
        if (hotseat != null) {
            collectHomeItems(hotseat, items)
        }

        if (items.isEmpty()) return

        val density = activity.resources.displayMetrics.density
        val baseDropPx = -110f * density
        val startScale = Config.iconStartScale
        val durationMs = Config.animDurationMs
        val staggerMs = Config.staggerDelayMs

        val loc = IntArray(2)
        val sorted = items.map { view ->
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
            val delay = (rowIndex * staggerMs).coerceAtMost(260L)
            val dropDistance = baseDropPx - (rowIndex * 18f * density)

            AnimCurves.animateIconFlyIn(
                view = view,
                startScale = startScale,
                startTranslationY = dropDistance,
                durationMs = durationMs,
                delayMs = delay
            )
        }
    }

    private fun collectHomeItems(group: ViewGroup, out: MutableList<View>) {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            val name = child.javaClass.simpleName
            when {
                name == "BubbleTextView" || name == "FolderIcon" || name.contains("AppWidgetHostView") -> {
                    if (child.visibility == View.VISIBLE) {
                        out.add(child)
                    }
                }
                child is ViewGroup -> collectHomeItems(child, out)
            }
        }
    }
}
