package com.joshuaglenlee.screenrecorder2.data

import android.content.Context
import android.content.SharedPreferences
import com.joshuaglenlee.screenrecorder2.model.RecordingSettings
import com.joshuaglenlee.screenrecorder2.model.ResolutionPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(readFromPrefs())
    val settings: StateFlow<RecordingSettings> = _settings.asStateFlow()

    fun updateResolution(preset: ResolutionPreset) {
        prefs.edit().putString(KEY_RESOLUTION, preset.name).apply()
        _settings.value = _settings.value.copy(resolution = preset)
    }

    fun updateFrameRate(fps: Int) {
        val valid = if (fps in RecordingSettings.SUPPORTED_FPS) fps else RecordingSettings.DEFAULT_FPS
        prefs.edit().putInt(KEY_FPS, valid).apply()
        _settings.value = _settings.value.copy(frameRate = valid)
    }

    fun updateBitrateMbps(bitrateMbps: Int) {
        val valid = if (bitrateMbps in RecordingSettings.SUPPORTED_BITRATES_MBPS) {
            bitrateMbps
        } else {
            RecordingSettings.DEFAULT_BITRATE_MBPS
        }
        prefs.edit().putInt(KEY_BITRATE_MBPS, valid).apply()
        _settings.value = _settings.value.copy(bitrateMbps = valid)
    }

    fun updateCountdownSeconds(seconds: Int) {
        val valid = if (seconds in RecordingSettings.SUPPORTED_COUNTDOWNS) {
            seconds
        } else {
            RecordingSettings.DEFAULT_COUNTDOWN_SECONDS
        }
        prefs.edit().putInt(KEY_COUNTDOWN_SEC, valid).apply()
        _settings.value = _settings.value.copy(countdownSeconds = valid)
    }

    fun updateMinimizeOnStart(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MINIMIZE_ON_START, enabled).apply()
        _settings.value = _settings.value.copy(minimizeOnStart = enabled)
    }

    private fun readFromPrefs(): RecordingSettings {
        val resolutionName = prefs.getString(KEY_RESOLUTION, ResolutionPreset.P1080.name)
        val resolution = ResolutionPreset.entries.firstOrNull { it.name == resolutionName }
            ?: ResolutionPreset.P1080
        val fps = prefs.getInt(KEY_FPS, RecordingSettings.DEFAULT_FPS)
            .takeIf { it in RecordingSettings.SUPPORTED_FPS }
            ?: RecordingSettings.DEFAULT_FPS
        val bitrate = prefs.getInt(KEY_BITRATE_MBPS, RecordingSettings.DEFAULT_BITRATE_MBPS)
            .takeIf { it in RecordingSettings.SUPPORTED_BITRATES_MBPS }
            ?: RecordingSettings.DEFAULT_BITRATE_MBPS
        val countdown = prefs.getInt(KEY_COUNTDOWN_SEC, RecordingSettings.DEFAULT_COUNTDOWN_SECONDS)
            .takeIf { it in RecordingSettings.SUPPORTED_COUNTDOWNS }
            ?: RecordingSettings.DEFAULT_COUNTDOWN_SECONDS
        val minimize = prefs.getBoolean(KEY_MINIMIZE_ON_START, true)

        return RecordingSettings(
            resolution = resolution,
            frameRate = fps,
            bitrateMbps = bitrate,
            countdownSeconds = countdown,
            minimizeOnStart = minimize,
        )
    }

    companion object {
        private const val PREFS_NAME = "screen_recorder_settings"
        private const val KEY_RESOLUTION = "resolution_preset"
        private const val KEY_FPS = "frame_rate"
        private const val KEY_BITRATE_MBPS = "bitrate_mbps"
        private const val KEY_COUNTDOWN_SEC = "countdown_seconds"
        private const val KEY_MINIMIZE_ON_START = "minimize_on_start"
    }
}
