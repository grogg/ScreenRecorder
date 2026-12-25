package com.joshuaglenlee.screenrecorder2.model

import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlin.math.min
import kotlin.math.roundToInt

object DisplayBoundsHelper {

    private const val ENCODER_ALIGNMENT = 16
    private const val MIN_DIMENSION = 160
    private const val MAX_NATIVE_SHORT_SIDE = 2160

    fun getDisplayDimensions(context: Context): CaptureDimensions {
        val densityDpi = context.resources.displayMetrics.densityDpi
        val wm = context.getSystemService(WindowManager::class.java)

        val (rawWidth, rawHeight) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            val bounds = wm.maximumWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val metrics: DisplayMetrics = context.resources.displayMetrics
            metrics.widthPixels to metrics.heightPixels
        }

        return CaptureDimensions(
            width = rawWidth.coerceAtLeast(MIN_DIMENSION),
            height = rawHeight.coerceAtLeast(MIN_DIMENSION),
            densityDpi = densityDpi.coerceAtLeast(DisplayMetrics.DENSITY_LOW),
        )
    }

    /**
     * Scales raw display dimensions to satisfy [preset] while preserving aspect ratio
     * and aligning both edges to a multiple of [alignment] required by H.264 encoders.
     */
    fun computeTargetDimensions(
        rawWidth: Int,
        rawHeight: Int,
        densityDpi: Int,
        preset: ResolutionPreset,
        alignment: Int = ENCODER_ALIGNMENT,
    ): CaptureDimensions {
        val safeW = rawWidth.coerceAtLeast(MIN_DIMENSION)
        val safeH = rawHeight.coerceAtLeast(MIN_DIMENSION)
        val shortSide = min(safeW, safeH)
        val maxShort = preset.maxShortSide ?: MAX_NATIVE_SHORT_SIDE

        val scale = if (shortSide > maxShort) {
            maxShort.toDouble() / shortSide.toDouble()
        } else {
            1.0
        }

        val scaledW = alignToMultiple((safeW * scale).roundToInt(), alignment)
        val scaledH = alignToMultiple((safeH * scale).roundToInt(), alignment)
        val scaledDpi = (densityDpi * scale).roundToInt().coerceAtLeast(DisplayMetrics.DENSITY_LOW)

        return CaptureDimensions(
            width = scaledW,
            height = scaledH,
            densityDpi = scaledDpi,
        )
    }

    fun alignToMultiple(value: Int, multiple: Int): Int {
        val step = multiple.coerceAtLeast(2)
        val rounded = (value / step) * step
        return rounded.coerceAtLeast(MIN_DIMENSION.coerceAtLeast(step))
    }
}
