package com.joshuaglenlee.screenrecorder2.recorder

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Screen recording engine backed by Android's [MediaRecorder] with [MediaRecorder.VideoSource.SURFACE],
 * matching the architecture used by Android System UI's own screen recorder.
 *
 * Accepts an optional pre-bound [existingVirtualDisplay] so Android 14+ single-app capture
 * (e.g. Google Chrome) can bind its projection immediately on consent even when a start
 * countdown is configured, then attach the encoder Surface via [VirtualDisplay.setSurface].
 */
class ScreenRecorderEngine(
    private val context: Context,
    private val width: Int,
    private val height: Int,
    private val densityDpi: Int,
    private val bitrateBps: Int,
    private val frameRate: Int,
    private val mediaProjection: MediaProjection,
    private val outputFileDescriptor: FileDescriptor?,
    private val outputFilePath: String?,
    private val callbackHandler: Handler,
    private val existingVirtualDisplay: VirtualDisplay? = null,
    private val onFinished: (Result<Unit>, Boolean) -> Unit,
) {

    private val isStarted = AtomicBoolean(false)
    private val isStopped = AtomicBoolean(false)
    private val lock = Any()

    private var mediaRecorder: MediaRecorder? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var startElapsedMs: Long = 0L

    @Volatile
    private var recorderError: Throwable? = null

    private val virtualDisplayCallback = object : VirtualDisplay.Callback() {
        override fun onPaused() {
            Log.d(TAG, "VirtualDisplay paused")
        }

        override fun onResumed() {
            Log.d(TAG, "VirtualDisplay resumed")
        }

        override fun onStopped() {
            Log.i(TAG, "VirtualDisplay stopped")
        }
    }

    /** Returns true if the recorder and VirtualDisplay started successfully. */
    fun start(): Boolean {
        if (!isStarted.compareAndSet(false, true)) return false
        var startError: Throwable? = null
        synchronized(lock) {
            try {
                val recorder = createConfiguredRecorder()
                recorder.prepare()
                val surface = recorder.surface

                val display = if (existingVirtualDisplay != null) {
                    existingVirtualDisplay.surface = surface
                    existingVirtualDisplay
                } else {
                    mediaProjection.createVirtualDisplay(
                        VIRTUAL_DISPLAY_NAME,
                        width,
                        height,
                        densityDpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                        surface,
                        virtualDisplayCallback,
                        callbackHandler,
                    )
                }

                if (display == null) {
                    throw IOException("Unable to create virtual display for capture")
                }

                recorder.start()
                mediaRecorder = recorder
                virtualDisplay = display
                startElapsedMs = SystemClock.elapsedRealtime()
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to start MediaRecorder session", t)
                startError = t
                if (existingVirtualDisplay != null && virtualDisplay == null) {
                    virtualDisplay = existingVirtualDisplay
                }
                releaseLocked()
            }
        }

        if (startError != null) {
            isStopped.set(true)
            onFinished(Result.failure(startError), false)
            return false
        }
        return true
    }

    fun requestStop() {
        if (!isStopped.compareAndSet(false, true)) return
        // Run stop/release off the caller thread (especially Main or MediaProjection callback thread).
        Thread(::stopAndRelease, "ScreenRecorderStop").start()
    }

    fun awaitStop(timeoutMs: Long = STOP_TIMEOUT_MS) {
        if (!isStarted.get()) return
        if (isStopped.compareAndSet(false, true)) {
            val stopThread = Thread(::stopAndRelease, "ScreenRecorderStop").apply { start() }
            runCatching { stopThread.join(timeoutMs) }
        }
    }

    private fun stopAndRelease() {
        var stopError: Throwable? = null
        var hasValidOutput = false

        synchronized(lock) {
            val recorder = mediaRecorder
            val elapsedMs = if (startElapsedMs > 0L) {
                SystemClock.elapsedRealtime() - startElapsedMs
            } else {
                0L
            }

            if (recorder != null) {
                if (elapsedMs >= MIN_VALID_DURATION_MS) {
                    try {
                        recorder.stop()
                        hasValidOutput = true
                    } catch (t: RuntimeException) {
                        Log.w(TAG, "MediaRecorder.stop() failed after ${elapsedMs}ms", t)
                        if (recorderError == null) {
                            stopError = t
                        }
                    }
                } else {
                    Log.i(TAG, "Recording stopped too quickly (${elapsedMs}ms); discarding empty clip")
                }
            } else if (isStarted.get()) {
                stopError = IOException("Recorder was not active")
            }

            releaseLocked()
        }

        if (hasValidOutput && outputFilePath != null) {
            hasValidOutput = hasMinimumOutputSize(File(outputFilePath).length())
        }

        val finalError = recorderError ?: stopError
        val result = if (finalError != null && !hasValidOutput) {
            Result.failure(finalError)
        } else {
            Result.success(Unit)
        }
        onFinished(result, hasValidOutput)
    }

    private fun createConfiguredRecorder(): MediaRecorder {
        val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }

        recorder.setOnErrorListener { _, what, extra ->
            Log.w(TAG, "MediaRecorder error: what=$what extra=$extra")
            recorderError = IOException("MediaRecorder error (what=$what, extra=$extra)")
            requestStop()
        }
        recorder.setOnInfoListener { _, what, extra ->
            Log.d(TAG, "MediaRecorder info: what=$what extra=$extra")
        }

        recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        recorder.setVideoSize(width, height)
        recorder.setVideoFrameRate(frameRate)
        recorder.setVideoEncodingBitRate(bitrateBps)

        when {
            outputFileDescriptor != null -> recorder.setOutputFile(outputFileDescriptor)
            outputFilePath != null -> recorder.setOutputFile(outputFilePath)
            else -> throw IOException("No valid output destination provided")
        }

        return recorder
    }

    private fun releaseLocked() {
        runCatching { virtualDisplay?.surface = null }
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        val recorder = mediaRecorder
        mediaRecorder = null
        if (recorder != null) {
            runCatching { recorder.reset() }
            runCatching { recorder.release() }
        }
        startElapsedMs = 0L
    }

    companion object {
        private const val TAG = "ScreenRecorderEngine"
        const val VIRTUAL_DISPLAY_NAME = "ScreenRecorderDisplay"
        private const val STOP_TIMEOUT_MS = 3_000L
        internal const val MIN_VALID_DURATION_MS = 350L
        internal const val MIN_OUTPUT_BYTES = 1_024L

        internal fun hasMinimumOutputSize(sizeBytes: Long): Boolean = sizeBytes >= MIN_OUTPUT_BYTES
    }
}
