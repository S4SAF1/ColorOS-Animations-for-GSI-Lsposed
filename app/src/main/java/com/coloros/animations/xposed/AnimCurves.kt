package com.coloros.animations.xposed

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.TimeInterpolator
import android.view.View
import android.view.animation.PathInterpolator

object AnimCurves {
    // ColorOS nonlinear deceleration (fast launch, silky settle)
    val COLOROS_DECEL: TimeInterpolator = PathInterpolator(0.20f, 0.95f, 0.30f, 1.0f)

    // ColorOS app launch / folder spring curve
    val COLOROS_APP_LAUNCH: TimeInterpolator = PathInterpolator(0.18f, 1.04f, 0.28f, 1.0f)

    // HyperOS Control Center / Quick Panel spring curve
    val HYPEROS_QS_SPRING: TimeInterpolator = PathInterpolator(0.22f, 1.12f, 0.36f, 1.0f)

    // Subtle spring overshoot for icon bounce
    val COLOROS_SPRING: TimeInterpolator = PathInterpolator(0.28f, 1.18f, 0.42f, 1.0f)

    // Smooth wallpaper zoom curve
    val WALLPAPER_ZOOM: TimeInterpolator = PathInterpolator(0.25f, 0.90f, 0.25f, 1.0f)

    // Energy wave expansion for AOD power & charging ripples
    val ENERGY_WAVE: TimeInterpolator = PathInterpolator(0.12f, 0.92f, 0.24f, 1.0f)

    fun animateIconFlyIn(
        view: View,
        startScale: Float,
        startTranslationY: Float,
        durationMs: Long,
        delayMs: Long
    ) {
        view.animate().cancel()
        view.scaleX = startScale
        view.scaleY = startScale
        view.translationY = startTranslationY
        view.alpha = 0f

        val scaleX = ObjectAnimator.ofFloat(view, View.SCALE_X, startScale, 1.0f)
        val scaleY = ObjectAnimator.ofFloat(view, View.SCALE_Y, startScale, 1.0f)
        val transY = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, startTranslationY, 0f)
        val alpha = ObjectAnimator.ofFloat(view, View.ALPHA, 0f, 1f).apply {
            duration = (durationMs * 0.45f).toLong().coerceAtLeast(120L)
        }

        AnimatorSet().apply {
            playTogether(scaleX, scaleY, transY, alpha)
            duration = durationMs
            startDelay = delayMs
            interpolator = COLOROS_DECEL
            start()
        }
    }

    fun animateViewPress(view: View, pressed: Boolean) {
        val targetScale = if (pressed) 0.90f else 1.0f
        view.animate()
            .scaleX(targetScale)
            .scaleY(targetScale)
            .setDuration(if (pressed) 110L else 260L)
            .setInterpolator(if (pressed) COLOROS_DECEL else COLOROS_SPRING)
            .start()
    }
}
