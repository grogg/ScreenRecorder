package com.joshuaglenlee.screenrecorder2.model

import android.net.Uri

enum class ResolutionPreset(val maxShortSide: Int?) {
    NATIVE(null),
    P1080(1080),
    P720(720),
}

data class RecordingSettings(
    val resolution: ResolutionPreset = ResolutionPreset.P1080,
    val frameRate: Int = DEFAULT_FPS,
    val bitrateMbps: Int = DEFAULT_BITRATE_MBPS,
    val countdownSeconds: Int = DEFAULT_COUNTDOWN_SECONDS,
    val minimizeOnStart: Boolean = true,
) {
    val bitrateBps: Int
        get() = bitrateMbps * 1_000_000

    companion object {
        const val DEFAULT_FPS = 30
        const val DEFAULT_BITRATE_MBPS = 8
        const val DEFAULT_COUNTDOWN_SECONDS = 3

        val SUPPORTED_FPS = listOf(30, 60)
        val SUPPORTED_BITRATES_MBPS = listOf(4, 8, 12, 16)
        val SUPPORTED_COUNTDOWNS = listOf(0, 3, 5)
    }
}

data class CaptureDimensions(
    val width: Int,
    val height: Int,
    val densityDpi: Int,
)

sealed interface RecordingState {
    data object Idle : RecordingState

    data class Countdown(val secondsRemaining: Int) : RecordingState

    data object Preparing : RecordingState

    data class Recording(
        val startTimeElapsedMs: Long,
        val width: Int,
        val height: Int,
        val frameRate: Int,
        val bitrateMbps: Int,
        val fileName: String,
    ) : RecordingState

    data object Saving : RecordingState
}

sealed interface RecordingEvent {
    data object Started : RecordingEvent
    data class Saved(val uri: Uri?, val displayName: String, val isScopedMediaStore: Boolean) : RecordingEvent
    data class Error(val message: String) : RecordingEvent
}

data class RecordedVideo(
    val id: Long,
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val dateAddedEpochSec: Long,
    val width: Int,
    val height: Int,
    val isLegacyFile: Boolean = false,
)

object FormatUtils {
    fun formatElapsed(totalSeconds: Long): String {
        val clamped = totalSeconds.coerceAtLeast(0L)
        val hours = clamped / 3600L
        val minutes = (clamped % 3600L) / 60L
        val seconds = clamped % 60L
        return if (hours > 0L) {
            String.format(java.util.Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(java.util.Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatDurationMs(durationMs: Long): String = formatElapsed(durationMs / 1000L)

    fun estimateBytes(elapsedSeconds: Long, bitrateMbps: Int): Long {
        if (elapsedSeconds <= 0L || bitrateMbps <= 0) return 0L
        // bits/sec -> bytes/sec = bitrateMbps * 1_000_000 / 8 = 125_000
        return elapsedSeconds * bitrateMbps.toLong() * 125_000L
    }

    fun formatFileSize(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe >= 1_073_741_824L -> String.format(java.util.Locale.US, "%.2f GB", safe / 1_073_741_824.0)
            safe >= 1_048_576L -> String.format(java.util.Locale.US, "%.1f MB", safe / 1_048_576.0)
            safe >= 1_024L -> String.format(java.util.Locale.US, "%d KB", safe / 1_024L)
            else -> "$safe B"
        }
    }
}
