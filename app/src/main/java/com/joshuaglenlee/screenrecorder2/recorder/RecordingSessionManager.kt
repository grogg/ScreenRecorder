package com.joshuaglenlee.screenrecorder2.recorder

import com.joshuaglenlee.screenrecorder2.model.RecordingEvent
import com.joshuaglenlee.screenrecorder2.model.RecordingState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared in-process state bridge between [com.joshuaglenlee.screenrecorder2.service.ScreenRecordService]
 * and the Compose UI layer. Keeps recording state accurate across rotations and
 * external stops (such as the system status bar chip or lock screen).
 */
object RecordingSessionManager {

    private val _state = MutableStateFlow<RecordingState>(RecordingState.Idle)
    val state: StateFlow<RecordingState> = _state.asStateFlow()

    private val _events = MutableSharedFlow<RecordingEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<RecordingEvent> = _events.asSharedFlow()

    private val _libraryVersion = MutableStateFlow(0)
    val libraryVersion: StateFlow<Int> = _libraryVersion.asStateFlow()

    fun updateState(newState: RecordingState) {
        _state.value = newState
    }

    fun emitEvent(event: RecordingEvent) {
        _events.tryEmit(event)
        if (event is RecordingEvent.Saved) {
            _libraryVersion.value += 1
        }
    }

    fun notifyLibraryChanged() {
        _libraryVersion.value += 1
    }
}
