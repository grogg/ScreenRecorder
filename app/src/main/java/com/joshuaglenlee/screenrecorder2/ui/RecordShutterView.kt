package com.joshuaglenlee.screenrecorder2.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.content.ContextCompat
import com.joshuaglenlee.screenrecorder2.R
import kotlin.math.min

/**
 * Custom shutter button supporting Idle (red circle), Countdown (muted circle),
 * Busy (indeterminate spinner), and Recording (pulsing ring + rounded square stop icon).
 */
class RecordShutterView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : View(context, attrs, defStyleAttr) {

    enum class Mode {
        IDLE,
        COUNTDOWN,
        BUSY,
        RECORDING,
    }

    private val density = context.resources.displayMetrics.density
    private fun dp(value: Float): Float = value * density

    private val colorPrimary = ContextCompat.getColor(context, R.color.app_crimson)
    private val colorOutline = ContextCompat.getColor(context, R.color.app_outline)
    private val colorSurfaceHigh = ContextCompat.getColor(context, R.color.app_surface_high)
    private val colorMuted = ContextCompat.getColor(context, R.color.app_ink_secondary)

    private val pulsePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3f)
        color = colorPrimary
    }

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(4f)
        color = colorOutline
    }

    private val backingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = colorSurfaceHigh
        alpha = (0.6f * 255).toInt()
    }

    private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = colorPrimary
    }

    private val spinnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(3f)
        strokeCap = Paint.Cap.ROUND
        color = colorPrimary
    }

    private val innerRect = RectF()
    private val spinnerRect = RectF()

    private var mode: Mode = Mode.IDLE
    private var morphProgress: Float = 0f // 0 = circle (idle), 1 = rounded square (recording)
    private var pulseFraction: Float = 0f
    private var spinnerAngle: Float = 0f

    private var morphAnimator: ValueAnimator? = null
    private var pulseAnimator: ValueAnimator? = null
    private var spinnerAnimator: ValueAnimator? = null

    init {
        isClickable = true
        isFocusable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    fun setMode(newMode: Mode) {
        if (mode == newMode) return
        mode = newMode
        isEnabled = newMode != Mode.BUSY

        val targetMorph = if (newMode == Mode.RECORDING) 1f else 0f
        morphAnimator?.cancel()
        morphAnimator = ValueAnimator.ofFloat(morphProgress, targetMorph).apply {
            duration = 240L
            interpolator = OvershootInterpolator(1.2f)
            addUpdateListener {
                morphProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }

        ringPaint.color = if (newMode == Mode.RECORDING) colorPrimary else colorOutline
        innerPaint.color = if (newMode == Mode.COUNTDOWN) colorMuted else colorPrimary

        contentDescription = context.getString(
            when (newMode) {
                Mode.RECORDING -> R.string.cd_stop_button
                Mode.COUNTDOWN -> R.string.cd_cancel_countdown
                else -> R.string.cd_record_button
            }
        )

        updateLoopAnimators()
        invalidate()
    }

    private fun updateLoopAnimators() {
        if (isAttachedToWindow && mode == Mode.RECORDING) {
            if (pulseAnimator == null) {
                pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = 1200L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = DecelerateInterpolator()
                    addUpdateListener {
                        pulseFraction = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }
        } else {
            pulseAnimator?.cancel()
            pulseAnimator = null
            pulseFraction = 0f
        }

        if (isAttachedToWindow && mode == Mode.BUSY) {
            if (spinnerAnimator == null) {
                spinnerAnimator = ValueAnimator.ofFloat(0f, 360f).apply {
                    duration = 900L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = LinearInterpolator()
                    addUpdateListener {
                        spinnerAngle = it.animatedValue as Float
                        invalidate()
                    }
                    start()
                }
            }
        } else {
            spinnerAnimator?.cancel()
            spinnerAnimator = null
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateLoopAnimators()
    }

    override fun onDetachedFromWindow() {
        morphAnimator?.cancel()
        pulseAnimator?.cancel()
        pulseAnimator = null
        spinnerAnimator?.cancel()
        spinnerAnimator = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val minDim = min(width, height).toFloat()

        // Outer expanding pulse ring during active recording
        if (mode == Mode.RECORDING) {
            val baseRadius = dp(46f)
            val expandedRadius = baseRadius + dp(20f) * pulseFraction
            val alpha = ((1f - pulseFraction) * 0.45f * 255).toInt().coerceIn(0, 255)
            pulsePaint.color = Color.argb(
                alpha,
                Color.red(colorPrimary),
                Color.green(colorPrimary),
                Color.blue(colorPrimary),
            )
            canvas.drawCircle(cx, cy, expandedRadius, pulsePaint)
        }

        // Fixed outer border ring and subtle backing
        val outerRadius = min(dp(46f), minDim / 2f - dp(2f))
        canvas.drawCircle(cx, cy, outerRadius - dp(2f), backingPaint)
        canvas.drawCircle(cx, cy, outerRadius, ringPaint)

        if (mode == Mode.BUSY) {
            val r = dp(18f)
            spinnerRect.set(cx - r, cy - r, cx + r, cy + r)
            canvas.drawArc(spinnerRect, spinnerAngle, 260f, false, spinnerPaint)
            return
        }

        // Morph inner shape between circle (64dp, corner 32dp) and stop square (34dp, corner 8dp)
        val clamped = morphProgress.coerceIn(0f, 1.15f)
        val size = dp(64f) + (dp(34f) - dp(64f)) * clamped
        val corner = (dp(32f) + (dp(8f) - dp(32f)) * clamped).coerceAtLeast(dp(4f))
        val half = size / 2f
        val pressScale = if (isPressed) 0.92f else 1f

        canvas.save()
        canvas.scale(pressScale, pressScale, cx, cy)
        innerRect.set(cx - half, cy - half, cx + half, cy + half)
        canvas.drawRoundRect(innerRect, corner, corner, innerPaint)
        canvas.restore()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
