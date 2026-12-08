package com.coloros.animations.xposed

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import kotlin.math.hypot

/**
 * Hardware-accelerated edge energy ripple overlays for:
 * 1) AOD Power Button press coming from the TOP-LEFT corner (tablet landscape).
 * 2) Charging plugged-in wave coming from the RIGHT side (tablet landscape USB-C port).
 */
class EdgeEnergyOverlayView(context: Context) : View(context) {

    enum class EffectType { POWER_TOP_LEFT, CHARGING_RIGHT }

    private var activeEffect: EffectType? = null
    private var progress = 0f
    private var animator: ValueAnimator? = null

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun trigger(type: EffectType) {
        activeEffect = type
        animator?.cancel()
        visibility = VISIBLE

        val dur = when (type) {
            EffectType.POWER_TOP_LEFT -> 680L
            EffectType.CHARGING_RIGHT -> 920L
        }

        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = dur
            interpolator = AnimCurves.ENERGY_WAVE
            addUpdateListener {
                progress = it.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    activeEffect = null
                    visibility = GONE
                }
            })
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val type = activeEffect ?: return
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        when (type) {
            EffectType.POWER_TOP_LEFT -> {
                // Tablet power button in top-left corner
                val originX = if (isLandscape) w * 0.04f else w * 0.08f
                val originY = 0f
                val maxR = hypot(w - originX, h) * 0.85f
                val currentR = maxR * progress
                val fade = (1f - progress).coerceIn(0f, 1f)

                val coreAlpha = (210 * fade).toInt().coerceIn(0, 255)
                val edgeAlpha = (90 * fade).toInt().coerceIn(0, 255)

                if (currentR > 4f) {
                    glowPaint.shader = RadialGradient(
                        originX, originY, currentR,
                        intArrayOf(
                            Color.argb(coreAlpha, 160, 215, 255),
                            Color.argb(edgeAlpha, 80, 165, 255),
                            Color.TRANSPARENT
                        ),
                        floatArrayOf(0f, 0.45f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawCircle(originX, originY, currentR, glowPaint)

                    ringPaint.color = Color.argb((230 * fade).toInt(), 210, 240, 255)
                    ringPaint.strokeWidth = (18f * (1f - progress * 0.7f)).coerceAtLeast(2f)
                    canvas.drawCircle(originX, originY, currentR * 0.78f, ringPaint)
                }
            }

            EffectType.CHARGING_RIGHT -> {
                // Tablet USB-C port on the right side in landscape (or bottom in portrait)
                val originX = if (isLandscape) w else w * 0.5f
                val originY = if (isLandscape) h * 0.5f else h
                val maxR = hypot(w, h * 0.6f) * 0.90f
                val currentR = maxR * progress
                val fade = (1f - progress * 0.92f).coerceIn(0f, 1f)

                if (currentR > 4f) {
                    glowPaint.shader = RadialGradient(
                        originX, originY, currentR,
                        intArrayOf(
                            Color.argb((220 * fade).toInt(), 75, 245, 165),
                            Color.argb((110 * fade).toInt(), 30, 200, 140),
                            Color.TRANSPARENT
                        ),
                        floatArrayOf(0f, 0.50f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    canvas.drawCircle(originX, originY, currentR, glowPaint)

                    // Dual concentric energy waves flowing inward from the right port
                    ringPaint.color = Color.argb((240 * fade).toInt(), 145, 255, 200)
                    ringPaint.strokeWidth = (14f * (1f - progress * 0.6f)).coerceAtLeast(2f)
                    canvas.drawCircle(originX, originY, currentR * 0.72f, ringPaint)

                    ringPaint.color = Color.argb((160 * fade).toInt(), 80, 235, 175)
                    ringPaint.strokeWidth = (8f * (1f - progress * 0.6f)).coerceAtLeast(1.5f)
                    canvas.drawCircle(originX, originY, currentR * 0.48f, ringPaint)
                }
            }
        }
    }

    companion object {
        private const val OVERLAY_TAG = "ColorOS_EdgeEnergyOverlay"

        fun attachOrGet(root: ViewGroup): EdgeEnergyOverlayView {
            val existing = root.findViewWithTag<EdgeEnergyOverlayView>(OVERLAY_TAG)
            if (existing != null) return existing

            return EdgeEnergyOverlayView(root.context).apply {
                tag = OVERLAY_TAG
                visibility = GONE
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                elevation = 999f
                root.addView(this)
            }
        }
    }
}
