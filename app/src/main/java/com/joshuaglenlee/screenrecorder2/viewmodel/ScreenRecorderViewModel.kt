package com.joshuaglenlee.screenrecorder2.viewmodel

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.joshuaglenlee.screenrecorder2.data.RecordingsRepository
import com.joshuaglenlee.screenrecorder2.data.SettingsRepository
import com.joshuaglenlee.screenrecorder2.model.CaptureDimensions
import com.joshuaglenlee.screenrecorder2.model.DisplayBoundsHelper
import com.joshuaglenlee.screenrecorder2.model.RecordedVideo
import com.joshuaglenlee.screenrecorder2.model.RecordingEvent
import com.joshuaglenlee.screenrecorder2.model.RecordingSettings
import com.joshuaglenlee.screenrecorder2.model.RecordingState
import com.joshuaglenlee.screenrecorder2.model.ResolutionPreset
import com.joshuaglenlee.screenrecorder2.recorder.RecordingSessionManager
import com.joshuaglenlee.screenrecorder2.service.ScreenRecordService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ScreenRecorderViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepository = SettingsRepository(application)
    private val recordingsRepository = RecordingsRepository(application)

    val settings: StateFlow<RecordingSettings> = settingsRepository.settings
    val recordingState: StateFlow<RecordingState> = RecordingSessionManager.state
    val events: SharedFlow<RecordingEvent> = RecordingSessionManager.events

    private val _recordings = MutableStateFlow<List<RecordedVideo>>(emptyList())
    val recordings: StateFlow<List<RecordedVideo>> = _recordings.asStateFlow()

    private val _isLoadingLibrary = MutableStateFlow(false)
    val isLoadingLibrary: StateFlow<Boolean> = _isLoadingLibrary.asStateFlow()

    private val _previewDimensions = MutableStateFlow(computePreviewDimensions(settings.value.resolution))
    val previewDimensions: StateFlow<CaptureDimensions> = _previewDimensions.asStateFlow()

    init {
        viewModelScope.launch {
            RecordingSessionManager.libraryVersion.collect {
                refreshRecordings()
            }
        }
    }

    fun refreshPreviewDimensions() {
        _previewDimensions.value = computePreviewDimensions(settings.value.resolution)
    }

    private fun computePreviewDimensions(preset: ResolutionPreset): CaptureDimensions {
        val raw = DisplayBoundsHelper.getDisplayDimensions(getApplication())
        return DisplayBoundsHelper.computeTargetDimensions(
            rawWidth = raw.width,
            rawHeight = raw.height,
            densityDpi = raw.densityDpi,
            preset = preset,
        )
    }

    fun updateResolution(preset: ResolutionPreset) {
        settingsRepository.updateResolution(preset)
        _previewDimensions.value = computePreviewDimensions(preset)
    }

    fun updateFrameRate(fps: Int) {
        settingsRepository.updateFrameRate(fps)
    }

    fun updateBitrateMbps(bitrateMbps: Int) {
        settingsRepository.updateBitrateMbps(bitrateMbps)
    }

    fun updateCountdownSeconds(seconds: Int) {
        settingsRepository.updateCountdownSeconds(seconds)
    }

    fun updateMinimizeOnStart(enabled: Boolean) {
        settingsRepository.updateMinimizeOnStart(enabled)
    }

    /**
     * Immediately starts [ScreenRecordService] while MediaProjection consent is fresh.
     * Any configured start countdown runs inside the foreground service so single-app
     * capture (which immediately switches focus to the chosen app) is never delayed or rejected.
     */
    fun startRecordingWithOptionalCountdown(
        resultCode: Int,
        resultData: Intent,
        onRecordingStarted: () -> Unit,
    ) {
        val currentSettings = settings.value
        val dims = computePreviewDimensions(currentSettings.resolution)
        _previewDimensions.value = dims

        val context = getApplication<Application>()
        val intent = ScreenRecordService.startIntent(
            context = context,
            resultCode = resultCode,
            resultData = resultData,
            width = dims.width,
            height = dims.height,
            dpi = dims.densityDpi,
            bitrateBps = currentSettings.bitrateBps,
            frameRate = currentSettings.frameRate,
            countdownSeconds = currentSettings.countdownSeconds,
        )
        ContextCompat.startForegroundService(context, intent)
        onRecordingStarted()
    }

    fun cancelCountdown() {
        stopRecording()
    }

    fun stopRecording() {
        val context = getApplication<Application>()
        runCatching {
            context.startService(ScreenRecordService.stopIntent(context))
        }
    }

    fun refreshRecordings() {
        viewModelScope.launch {
            _isLoadingLibrary.value = true
            _recordings.value = recordingsRepository.loadRecordings()
            _isLoadingLibrary.value = false
        }
    }

    suspend fun loadThumbnail(video: RecordedVideo): Bitmap? = recordingsRepository.loadThumbnail(video)

    fun deleteRecording(video: RecordedVideo, onFailure: () -> Unit) {
        viewModelScope.launch {
            val deleted = recordingsRepository.deleteRecording(video)
            if (deleted) {
                RecordingSessionManager.notifyLibraryChanged()
            } else {
                onFailure()
            }
        }
    }
}
