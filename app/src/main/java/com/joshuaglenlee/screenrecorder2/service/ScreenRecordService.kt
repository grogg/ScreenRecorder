package com.joshuaglenlee.screenrecorder2.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.IntentCompat
import com.joshuaglenlee.screenrecorder2.MainActivity
import com.joshuaglenlee.screenrecorder2.R
import com.joshuaglenlee.screenrecorder2.data.OutputTarget
import com.joshuaglenlee.screenrecorder2.data.RecordingsRepository
import com.joshuaglenlee.screenrecorder2.model.RecordingEvent
import com.joshuaglenlee.screenrecorder2.model.RecordingSettings
import com.joshuaglenlee.screenrecorder2.model.RecordingState
import com.joshuaglenlee.screenrecorder2.recorder.RecordingSessionManager
import com.joshuaglenlee.screenrecorder2.recorder.ScreenRecorderEngine
import java.util.concurrent.atomic.AtomicBoolean

class ScreenRecordService : Service() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var countdownRunnable: Runnable? = null

    private var callbackThread: HandlerThread? = null
    private var callbackHandler: Handler? = null
    private var mediaProjection: MediaProjection? = null
    private var pendingVirtualDisplay: VirtualDisplay? = null
    private var recorderEngine: ScreenRecorderEngine? = null
    private var outputTarget: OutputTarget? = null
    private val isStopping = AtomicBoolean(false)

    @Volatile
    private var stoppedBySystem = false

    private lateinit var recordingsRepository: RecordingsRepository
    private lateinit var notificationManager: NotificationManager

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.i(TAG, "MediaProjection.Callback.onStop() invoked by system")
            stoppedBySystem = true
            stopCaptureSession()
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            // Keep VirtualDisplay matched to MediaCodec's fixed input Surface size so single-app
            // window transitions (e.g. Chrome) scale cleanly instead of stalling the encoder.
            Log.d(TAG, "Captured content resized: ${width}x${height}")
        }

        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            Log.d(TAG, "Captured content visibility changed: isVisible=$isVisible")
        }
    }

    override fun onCreate() {
        super.onCreate()
        recordingsRepository = RecordingsRepository(this)
        notificationManager = getSystemService(NotificationManager::class.java)
        ensureNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopCaptureSession()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                handleStartAction(intent)
                return START_NOT_STICKY
            }
            else -> {
                stopSelf()
                return START_NOT_STICKY
            }
        }
    }

    private fun handleStartAction(intent: Intent) {
        if (recorderEngine != null || countdownRunnable != null) return

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val resultData = IntentCompat.getParcelableExtra(intent, EXTRA_RESULT_DATA, Intent::class.java)
        if (resultCode != Activity.RESULT_OK || resultData == null) {
            RecordingSessionManager.updateState(RecordingState.Idle)
            RecordingSessionManager.emitEvent(
                RecordingEvent.Error(getString(R.string.status_permission_denied))
            )
            stopSelf()
            return
        }

        val width = intent.getIntExtra(EXTRA_WIDTH, 1080)
        val height = intent.getIntExtra(EXTRA_HEIGHT, 1920)
        val dpi = intent.getIntExtra(EXTRA_DPI, resources.displayMetrics.densityDpi)
        val bitrateBps = intent.getIntExtra(
            EXTRA_BITRATE_BPS,
            RecordingSettings.DEFAULT_BITRATE_MBPS * 1_000_000,
        )
        val frameRate = intent.getIntExtra(EXTRA_FRAME_RATE, RecordingSettings.DEFAULT_FPS)
        val countdownSeconds = intent.getIntExtra(EXTRA_COUNTDOWN_SECONDS, 0).coerceAtLeast(0)

        RecordingSessionManager.updateState(RecordingState.Preparing)
        isStopping.set(false)
        stoppedBySystem = false

        // Android 14+ requires startForeground with mediaProjection type IMMEDIATELY on consent
        // and BEFORE getMediaProjection(), even if a start countdown is configured.
        try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID_RECORDING,
                buildRecordingNotification(
                    title = if (countdownSeconds > 0) {
                        getString(R.string.status_countdown, countdownSeconds)
                    } else {
                        getString(R.string.notification_recording_title)
                    }
                ),
                fgsType,
            )
        } catch (t: Throwable) {
            failStart(t.localizedMessage ?: getString(R.string.status_permission_denied))
            return
        }

        val projectionManager = getSystemService(MediaProjectionManager::class.java)
        val projection = try {
            projectionManager?.getMediaProjection(resultCode, resultData)
        } catch (t: Throwable) {
            failStart(t.localizedMessage ?: getString(R.string.status_permission_denied))
            return
        }

        if (projection == null) {
            failStart(getString(R.string.status_permission_denied))
            return
        }
        mediaProjection = projection

        val thread = HandlerThread("MediaProjectionCallback").apply { start() }
        val handler = Handler(thread.looper)
        callbackThread = thread
        callbackHandler = handler

        // Android 14+ requires registering a callback BEFORE createVirtualDisplay().
        projection.registerCallback(projectionCallback, handler)

        if (countdownSeconds > 0) {
            // Bind VirtualDisplay immediately while single-app consent (e.g. Chrome) is fresh,
            // keeping surface null until countdown completes so Android 14+ won't drop the token.
            pendingVirtualDisplay = runCatching {
                projection.createVirtualDisplay(
                    ScreenRecorderEngine.VIRTUAL_DISPLAY_NAME,
                    width,
                    height,
                    dpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    null,
                    null,
                    handler,
                )
            }.onFailure { t ->
                Log.w(TAG, "Failed to pre-bind VirtualDisplay during countdown", t)
            }.getOrNull()

            startCountdownThenRecord(
                initialSeconds = countdownSeconds,
                projection = projection,
                handler = handler,
                width = width,
                height = height,
                dpi = dpi,
                bitrateBps = bitrateBps,
                frameRate = frameRate,
            )
        } else {
            beginEncoding(
                projection = projection,
                handler = handler,
                width = width,
                height = height,
                dpi = dpi,
                bitrateBps = bitrateBps,
                frameRate = frameRate,
            )
        }
    }

    private fun startCountdownThenRecord(
        initialSeconds: Int,
        projection: MediaProjection,
        handler: Handler,
        width: Int,
        height: Int,
        dpi: Int,
        bitrateBps: Int,
        frameRate: Int,
    ) {
        var remaining = initialSeconds
        val tick = object : Runnable {
            override fun run() {
                if (isStopping.get() || mediaProjection == null) {
                    countdownRunnable = null
                    return
                }
                if (remaining > 0) {
                    RecordingSessionManager.updateState(RecordingState.Countdown(remaining))
                    runCatching {
                        notificationManager.notify(
                            NOTIFICATION_ID_RECORDING,
                            buildRecordingNotification(
                                title = getString(R.string.status_countdown, remaining)
                            ),
                        )
                    }
                    remaining -= 1
                    mainHandler.postDelayed(this, 1_000L)
                } else {
                    countdownRunnable = null
                    beginEncoding(
                        projection = projection,
                        handler = handler,
                        width = width,
                        height = height,
                        dpi = dpi,
                        bitrateBps = bitrateBps,
                        frameRate = frameRate,
                    )
                }
            }
        }
        countdownRunnable = tick
        mainHandler.post(tick)
    }

    private fun beginEncoding(
        projection: MediaProjection,
        handler: Handler,
        width: Int,
        height: Int,
        dpi: Int,
        bitrateBps: Int,
        frameRate: Int,
    ) {
        if (isStopping.get() || mediaProjection == null) {
            cleanupProjectionAndStopSelf()
            return
        }

        val target = recordingsRepository.createOutputTarget()
        if (target == null) {
            failStart(getString(R.string.error_storage_create))
            return
        }
        outputTarget = target

        runCatching {
            notificationManager.notify(
                NOTIFICATION_ID_RECORDING,
                buildRecordingNotification(title = getString(R.string.notification_recording_title)),
            )
        }

        val preboundDisplay = pendingVirtualDisplay
        pendingVirtualDisplay = null

        val engine = ScreenRecorderEngine(
            context = this,
            width = width,
            height = height,
            densityDpi = dpi,
            bitrateBps = bitrateBps,
            frameRate = frameRate,
            mediaProjection = projection,
            outputFileDescriptor = target.fileDescriptor?.fileDescriptor,
            outputFilePath = target.filePath,
            callbackHandler = handler,
            existingVirtualDisplay = preboundDisplay,
            onFinished = { result, hasValidOutput ->
                handleEngineFinished(target, result, hasValidOutput)
            },
        )
        recorderEngine = engine

        if (engine.start()) {
            RecordingSessionManager.updateState(
                RecordingState.Recording(
                    startTimeElapsedMs = SystemClock.elapsedRealtime(),
                    width = width,
                    height = height,
                    frameRate = frameRate,
                    bitrateMbps = bitrateBps / 1_000_000,
                    fileName = target.displayName,
                )
            )
            RecordingSessionManager.emitEvent(RecordingEvent.Started)
        }
    }

    private fun cancelCountdownRunnable() {
        countdownRunnable?.let { mainHandler.removeCallbacks(it) }
        countdownRunnable = null
    }

    private fun stopCaptureSession() {
        if (!isStopping.compareAndSet(false, true)) return
        cancelCountdownRunnable()
        val engine = recorderEngine
        if (engine != null) {
            RecordingSessionManager.updateState(RecordingState.Saving)
            engine.requestStop()
        } else {
            cleanupProjectionAndStopSelf()
        }
    }

    private fun handleEngineFinished(
        target: OutputTarget,
        result: Result<Unit>,
        hasValidOutput: Boolean,
    ) {
        val succeeded = result.isSuccess && hasValidOutput
        recordingsRepository.finalizeOutputTarget(target, keepFile = succeeded)

        if (succeeded) {
            RecordingSessionManager.emitEvent(
                RecordingEvent.Saved(
                    uri = target.uri,
                    displayName = target.displayName,
                    isScopedMediaStore = target.isScopedMediaStore,
                )
            )
            postSavedNotification(target.uri, target.displayName)
        } else {
            val thrownMessage = result.exceptionOrNull()?.localizedMessage
            val userMessage = when {
                thrownMessage != null -> getString(R.string.error_generic_recording, thrownMessage)
                stoppedBySystem -> getString(R.string.error_stopped_by_system)
                else -> getString(R.string.error_no_frames_captured)
            }
            RecordingSessionManager.emitEvent(RecordingEvent.Error(userMessage))
        }

        recorderEngine = null
        outputTarget = null
        cleanupProjectionAndStopSelf()
    }

    private fun failStart(message: String) {
        cancelCountdownRunnable()
        outputTarget?.let { target ->
            recordingsRepository.finalizeOutputTarget(target, keepFile = false)
            outputTarget = null
        }
        RecordingSessionManager.emitEvent(RecordingEvent.Error(message))
        cleanupProjectionAndStopSelf()
    }

    private fun cleanupProjectionAndStopSelf() {
        cancelCountdownRunnable()
        pendingVirtualDisplay?.let { display ->
            runCatching { display.surface = null }
            runCatching { display.release() }
        }
        pendingVirtualDisplay = null

        val projection = mediaProjection
        mediaProjection = null
        if (projection != null) {
            runCatching { projection.unregisterCallback(projectionCallback) }
            runCatching { projection.stop() }
        }
        callbackThread?.quitSafely()
        callbackThread = null
        callbackHandler = null

        RecordingSessionManager.updateState(RecordingState.Idle)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        cancelCountdownRunnable()
        recorderEngine?.awaitStop()
        cleanupProjectionAndStopSelf()
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_description)
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    private fun buildRecordingNotification(title: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, ScreenRecordService::class.java).apply {
                action = ACTION_STOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_record)
            .setContentTitle(title)
            .setContentText(getString(R.string.notification_recording_text))
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openAppIntent)
            .setColor(getColor(R.color.brand_crimson))
            .addAction(
                R.drawable.ic_stat_record,
                getString(R.string.notification_action_stop),
                stopIntent,
            )
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun postSavedNotification(uri: Uri?, displayName: String) {
        if (uri == null) return
        val playIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            2,
            playIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_record)
            .setContentTitle(getString(R.string.notification_saved_title))
            .setContentText(getString(R.string.notification_saved_text, displayName))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setColor(getColor(R.color.brand_crimson))
            .build()

        runCatching {
            notificationManager.notify(NOTIFICATION_ID_SAVED, notification)
        }
    }

    companion object {
        private const val TAG = "ScreenRecordService"
        private const val CHANNEL_ID = "screen_recording_channel"
        private const val NOTIFICATION_ID_RECORDING = 1001
        private const val NOTIFICATION_ID_SAVED = 1002

        const val ACTION_START = "com.joshuaglenlee.screenrecorder2.action.START_RECORDING"
        const val ACTION_STOP = "com.joshuaglenlee.screenrecorder2.action.STOP_RECORDING"

        private const val EXTRA_RESULT_CODE = "extra_result_code"
        private const val EXTRA_RESULT_DATA = "extra_result_data"
        private const val EXTRA_WIDTH = "extra_width"
        private const val EXTRA_HEIGHT = "extra_height"
        private const val EXTRA_DPI = "extra_dpi"
        private const val EXTRA_BITRATE_BPS = "extra_bitrate_bps"
        private const val EXTRA_FRAME_RATE = "extra_frame_rate"
        private const val EXTRA_COUNTDOWN_SECONDS = "extra_countdown_seconds"

        fun startIntent(
            context: Context,
            resultCode: Int,
            resultData: Intent,
            width: Int,
            height: Int,
            dpi: Int,
            bitrateBps: Int,
            frameRate: Int,
            countdownSeconds: Int,
        ): Intent = Intent(context, ScreenRecordService::class.java).apply {
            action = ACTION_START
            putExtra(EXTRA_RESULT_CODE, resultCode)
            putExtra(EXTRA_RESULT_DATA, resultData)
            putExtra(EXTRA_WIDTH, width)
            putExtra(EXTRA_HEIGHT, height)
            putExtra(EXTRA_DPI, dpi)
            putExtra(EXTRA_BITRATE_BPS, bitrateBps)
            putExtra(EXTRA_FRAME_RATE, frameRate)
            putExtra(EXTRA_COUNTDOWN_SECONDS, countdownSeconds)
        }

        fun stopIntent(context: Context): Intent = Intent(context, ScreenRecordService::class.java).apply {
            action = ACTION_STOP
        }
    }
}
