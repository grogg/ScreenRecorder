package com.joshuaglenlee.screenrecorder2

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.joshuaglenlee.screenrecorder2.databinding.ActivityMainBinding
import com.joshuaglenlee.screenrecorder2.model.CaptureDimensions
import com.joshuaglenlee.screenrecorder2.model.FormatUtils
import com.joshuaglenlee.screenrecorder2.model.RecordedVideo
import com.joshuaglenlee.screenrecorder2.model.RecordingEvent
import com.joshuaglenlee.screenrecorder2.model.RecordingSettings
import com.joshuaglenlee.screenrecorder2.model.RecordingState
import com.joshuaglenlee.screenrecorder2.model.ResolutionPreset
import com.joshuaglenlee.screenrecorder2.ui.RecordShutterView
import com.joshuaglenlee.screenrecorder2.ui.RecordingsAdapter
import com.joshuaglenlee.screenrecorder2.viewmodel.ScreenRecorderViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private enum class Destination(val menuItemId: Int) {
        RECORD(R.id.nav_record),
        LIBRARY(R.id.nav_library),
        SETTINGS(R.id.nav_settings);

        companion object {
            fun fromMenuId(id: Int): Destination =
                entries.firstOrNull { it.menuItemId == id } ?: RECORD
        }
    }

    private lateinit var binding: ActivityMainBinding
    private val viewModel: ScreenRecorderViewModel by viewModels()

    private lateinit var recordingsAdapter: RecordingsAdapter
    private var currentDestination: Destination = Destination.RECORD
    private var elapsedTickerJob: Job? = null
    private var suppressSettingsCallbacks = false
    private var pendingMinimizeOnStart = false

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            selectDestination(Destination.RECORD)
        }
    }

    private val mediaProjectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            pendingMinimizeOnStart = viewModel.settings.value.minimizeOnStart
            viewModel.startRecordingWithOptionalCountdown(
                resultCode = result.resultCode,
                resultData = data,
            )
        } else {
            pendingMinimizeOnStart = false
            showSnackbar(getString(R.string.status_permission_denied))
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        // Proceed regardless of grant state; Android 15+ exposes the system Stop chip.
        requestCapturePermission()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val isNightMode = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isNightMode
            isAppearanceLightNavigationBars = !isNightMode
        }

        applyEdgeToEdgeInsets()

        currentDestination = savedInstanceState
            ?.getString(KEY_DESTINATION)
            ?.let { name -> runCatching { Destination.valueOf(name) }.getOrNull() }
            ?: Destination.RECORD

        onBackPressedDispatcher.addCallback(this, backCallback)

        setupNavigation()
        setupRecorderViews()
        setupLibraryViews()
        setupSettingsViews()
        observeViewModel()

        selectDestination(currentDestination)
        viewModel.refreshPreviewDimensions()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_DESTINATION, currentDestination.name)
    }

    override fun onDestroy() {
        elapsedTickerJob?.cancel()
        super.onDestroy()
    }

    private fun applyEdgeToEdgeInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootContainer) { _, insets ->
            val safeInsets = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            if (binding.bottomNav != null) {
                binding.snackbarAnchor.updatePadding(
                    left = safeInsets.left,
                    top = safeInsets.top,
                    right = safeInsets.right,
                )
                binding.bottomNav?.updatePadding(
                    left = safeInsets.left,
                    right = safeInsets.right,
                    bottom = safeInsets.bottom,
                )
            } else {
                binding.navRail?.updatePadding(
                    left = safeInsets.left,
                    top = safeInsets.top,
                    bottom = safeInsets.bottom,
                )
                binding.snackbarAnchor.updatePadding(
                    top = safeInsets.top,
                    right = safeInsets.right,
                    bottom = safeInsets.bottom,
                )
            }
            insets
        }
        ViewCompat.requestApplyInsets(binding.rootContainer)
    }

    private fun setupNavigation() {
        binding.bottomNav?.setOnItemSelectedListener { item ->
            selectDestination(Destination.fromMenuId(item.itemId), syncNavSelection = false)
            true
        }
        binding.navRail?.setOnItemSelectedListener { item ->
            selectDestination(Destination.fromMenuId(item.itemId), syncNavSelection = false)
            true
        }
    }

    private fun selectDestination(destination: Destination, syncNavSelection: Boolean = true) {
        currentDestination = destination
        backCallback.isEnabled = destination != Destination.RECORD

        binding.recorderScreen.root.visibility = if (destination == Destination.RECORD) View.VISIBLE else View.GONE
        binding.libraryScreen.root.visibility = if (destination == Destination.LIBRARY) View.VISIBLE else View.GONE
        binding.settingsScreen.root.visibility = if (destination == Destination.SETTINGS) View.VISIBLE else View.GONE

        if (syncNavSelection) {
            binding.bottomNav?.let { nav ->
                if (nav.selectedItemId != destination.menuItemId) {
                    nav.selectedItemId = destination.menuItemId
                }
            }
            binding.navRail?.let { rail ->
                if (rail.selectedItemId != destination.menuItemId) {
                    rail.selectedItemId = destination.menuItemId
                }
            }
        }
    }

    private fun setupRecorderViews() {
        val recorder = binding.recorderScreen
        recorder.recordShutter.setOnClickListener {
            when (viewModel.recordingState.value) {
                is RecordingState.Recording -> viewModel.stopRecording()
                is RecordingState.Countdown -> viewModel.cancelCountdown()
                RecordingState.Idle -> startCaptureFlow()
                RecordingState.Preparing, RecordingState.Saving -> Unit
            }
        }

        val openSettings = View.OnClickListener { selectDestination(Destination.SETTINGS) }
        recorder.tileResolution.setOnClickListener(openSettings)
        recorder.tileFps.setOnClickListener(openSettings)
        recorder.tileBitrate.setOnClickListener(openSettings)
        recorder.tileCountdown.setOnClickListener(openSettings)
    }

    private fun setupLibraryViews() {
        val library = binding.libraryScreen
        recordingsAdapter = RecordingsAdapter(
            scope = lifecycleScope,
            loadThumbnail = viewModel::loadThumbnail,
            onPlay = ::playVideo,
            onShare = ::shareVideo,
            onDelete = ::confirmDeleteVideo,
        )
        library.recordingsRecyclerView.apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = recordingsAdapter
        }
        library.refreshLibraryButton.setOnClickListener { viewModel.refreshRecordings() }
        library.emptyLibraryCtaButton.setOnClickListener { selectDestination(Destination.RECORD) }
    }

    private fun setupSettingsViews() {
        val settingsUi = binding.settingsScreen

        settingsUi.chipFps30.text = getString(R.string.settings_fps_value, 30)
        settingsUi.chipFps60.text = getString(R.string.settings_fps_value, 60)
        settingsUi.chipBitrate4.text = getString(R.string.settings_bitrate_value, 4)
        settingsUi.chipBitrate8.text = getString(R.string.settings_bitrate_value, 8)
        settingsUi.chipBitrate12.text = getString(R.string.settings_bitrate_value, 12)
        settingsUi.chipBitrate16.text = getString(R.string.settings_bitrate_value, 16)
        settingsUi.chipCountdown3.text = getString(R.string.settings_countdown_seconds, 3)
        settingsUi.chipCountdown5.text = getString(R.string.settings_countdown_seconds, 5)

        settingsUi.storageValueText.setText(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                R.string.settings_storage_scoped_value
            } else {
                R.string.settings_storage_legacy_value
            }
        )

        settingsUi.resolutionChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (suppressSettingsCallbacks) return@setOnCheckedStateChangeListener
            val preset = when (checkedIds.firstOrNull()) {
                R.id.chipResNative -> ResolutionPreset.NATIVE
                R.id.chipRes720p -> ResolutionPreset.P720
                else -> ResolutionPreset.P1080
            }
            viewModel.updateResolution(preset)
        }

        settingsUi.fpsChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (suppressSettingsCallbacks) return@setOnCheckedStateChangeListener
            val fps = if (checkedIds.firstOrNull() == R.id.chipFps60) 60 else 30
            viewModel.updateFrameRate(fps)
        }

        settingsUi.bitrateChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (suppressSettingsCallbacks) return@setOnCheckedStateChangeListener
            val bitrate = when (checkedIds.firstOrNull()) {
                R.id.chipBitrate4 -> 4
                R.id.chipBitrate12 -> 12
                R.id.chipBitrate16 -> 16
                else -> 8
            }
            viewModel.updateBitrateMbps(bitrate)
        }

        settingsUi.countdownChipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            if (suppressSettingsCallbacks) return@setOnCheckedStateChangeListener
            val seconds = when (checkedIds.firstOrNull()) {
                R.id.chipCountdown0 -> 0
                R.id.chipCountdown5 -> 5
                else -> 3
            }
            viewModel.updateCountdownSeconds(seconds)
        }

        settingsUi.minimizeOnStartSwitch.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSettingsCallbacks) return@setOnCheckedChangeListener
            viewModel.updateMinimizeOnStart(isChecked)
        }
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.settings.collect { settings ->
                        renderSettings(settings)
                        renderRecorderSpecs(settings, viewModel.previewDimensions.value)
                    }
                }
                launch {
                    viewModel.previewDimensions.collect { dims ->
                        renderRecorderSpecs(viewModel.settings.value, dims)
                        if (viewModel.recordingState.value !is RecordingState.Recording) {
                            binding.recorderScreen.heroMetricText.text = "${dims.width}×${dims.height}"
                        }
                    }
                }
                launch {
                    viewModel.recordingState.collect { state ->
                        renderRecordingState(state, viewModel.previewDimensions.value)
                    }
                }
                launch {
                    viewModel.recordings.collect { list ->
                        renderLibrary(list, viewModel.isLoadingLibrary.value)
                    }
                }
                launch {
                    viewModel.isLoadingLibrary.collect { loading ->
                        renderLibrary(viewModel.recordings.value, loading)
                    }
                }
                launch {
                    viewModel.events.collect { event ->
                        when (event) {
                            RecordingEvent.Started -> {
                                if (pendingMinimizeOnStart) {
                                    pendingMinimizeOnStart = false
                                    moveTaskToBack(true)
                                }
                            }
                            is RecordingEvent.Saved -> {
                                pendingMinimizeOnStart = false
                                val messageRes = if (event.isScopedMediaStore) {
                                    R.string.status_saved
                                } else {
                                    R.string.status_saved_local
                                }
                                showSnackbar(getString(messageRes))
                            }
                            is RecordingEvent.Error -> {
                                pendingMinimizeOnStart = false
                                showSnackbar(event.message)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun renderRecorderSpecs(settings: RecordingSettings, dims: CaptureDimensions) {
        val recorder = binding.recorderScreen
        recorder.specResolutionValue.text = "${dims.width}×${dims.height}"
        recorder.specFpsValue.text = getString(R.string.settings_fps_value, settings.frameRate)
        recorder.specBitrateValue.text = getString(R.string.settings_bitrate_value, settings.bitrateMbps)
        recorder.specCountdownValue.text = if (settings.countdownSeconds == 0) {
            getString(R.string.settings_countdown_off)
        } else {
            getString(R.string.settings_countdown_seconds, settings.countdownSeconds)
        }
    }

    private fun renderRecordingState(state: RecordingState, previewDims: CaptureDimensions) {
        val recorder = binding.recorderScreen
        val isRecording = state is RecordingState.Recording
        val isCountdown = state is RecordingState.Countdown

        recorder.statusBadge.setBackgroundResource(
            if (isRecording) R.drawable.bg_status_pill_live else R.drawable.bg_status_pill_idle
        )
        recorder.statusBadgeText.setText(if (isRecording) R.string.badge_live else R.string.badge_idle)
        recorder.statusBadgeText.setTextColor(
            ContextCompat.getColor(this, if (isRecording) R.color.app_on_crimson_container else R.color.app_ink_secondary)
        )

        val dotDrawable = recorder.statusDot.background?.mutate() as? GradientDrawable
        dotDrawable?.setColor(
            ContextCompat.getColor(this, if (isRecording) R.color.app_crimson else R.color.app_ink_secondary)
        )
        if (isRecording) {
            if (recorder.statusDot.animation == null) {
                val pulse = AlphaAnimation(1f, 0.25f).apply {
                    duration = 650L
                    repeatMode = Animation.REVERSE
                    repeatCount = Animation.INFINITE
                }
                recorder.statusDot.startAnimation(pulse)
            }
        } else {
            recorder.statusDot.clearAnimation()
            recorder.statusDot.alpha = 1f
        }

        recorder.heroCard.strokeColor = ContextCompat.getColor(
            this,
            if (isRecording) R.color.app_crimson_border_live else R.color.app_outline_variant,
        )
        recorder.heroGlow.setBackgroundResource(
            if (isRecording) R.drawable.bg_hero_glow_live else R.drawable.bg_hero_glow
        )

        recorder.statusText.text = when (state) {
            RecordingState.Idle -> getString(R.string.status_ready)
            is RecordingState.Countdown -> getString(R.string.status_countdown, state.secondsRemaining)
            RecordingState.Preparing -> getString(R.string.status_preparing)
            is RecordingState.Recording -> getString(R.string.status_recording)
            RecordingState.Saving -> getString(R.string.status_saving)
        }
        recorder.statusText.setTextColor(
            ContextCompat.getColor(this, if (isRecording) R.color.app_crimson else R.color.app_ink_secondary)
        )

        recorder.timerText.setTextColor(
            ContextCompat.getColor(
                this,
                if (isRecording || isCountdown) R.color.app_ink_primary else R.color.app_timer_idle,
            )
        )

        recorder.heroHintText.setText(
            if (isRecording) R.string.hero_hint_recording else R.string.hero_hint_ready
        )

        recorder.actionLabelText.setText(
            when {
                isRecording -> R.string.action_stop_recording
                isCountdown -> R.string.action_cancel_countdown
                else -> R.string.action_start_recording
            }
        )

        recorder.recordShutter.setMode(
            when (state) {
                is RecordingState.Recording -> RecordShutterView.Mode.RECORDING
                is RecordingState.Countdown -> RecordShutterView.Mode.COUNTDOWN
                RecordingState.Preparing, RecordingState.Saving -> RecordShutterView.Mode.BUSY
                RecordingState.Idle -> RecordShutterView.Mode.IDLE
            }
        )

        elapsedTickerJob?.cancel()
        when (state) {
            is RecordingState.Recording -> {
                elapsedTickerJob = lifecycleScope.launch {
                    while (true) {
                        val elapsedSec = ((SystemClock.elapsedRealtime() - state.startTimeElapsedMs) / 1000L)
                            .coerceAtLeast(0L)
                        recorder.timerText.text = FormatUtils.formatElapsed(elapsedSec)
                        val estSize = FormatUtils.formatFileSize(
                            FormatUtils.estimateBytes(elapsedSec, state.bitrateMbps)
                        )
                        recorder.heroMetricText.text = "${getString(R.string.metric_estimated_size)}: $estSize"
                        delay(250L)
                    }
                }
            }
            is RecordingState.Countdown -> {
                recorder.timerText.text = state.secondsRemaining.toString()
                recorder.heroMetricText.text = "${previewDims.width}×${previewDims.height}"
            }
            else -> {
                recorder.timerText.text = "00:00"
                recorder.heroMetricText.text = "${previewDims.width}×${previewDims.height}"
            }
        }
    }

    private fun renderLibrary(list: List<RecordedVideo>, isLoading: Boolean) {
        val library = binding.libraryScreen
        library.libraryCountText.text = if (list.size == 1) {
            getString(R.string.library_count_singular)
        } else {
            getString(R.string.library_count_plural, list.size)
        }

        val showLoading = isLoading && list.isEmpty()
        val showEmpty = !isLoading && list.isEmpty()
        library.libraryLoadingIndicator.visibility = if (showLoading) View.VISIBLE else View.GONE
        library.libraryEmptyCard.visibility = if (showEmpty) View.VISIBLE else View.GONE
        library.recordingsRecyclerView.visibility = if (!showLoading && !showEmpty) View.VISIBLE else View.GONE

        recordingsAdapter.submitList(list)
    }

    private fun renderSettings(settings: RecordingSettings) {
        val settingsUi = binding.settingsScreen
        suppressSettingsCallbacks = true
        try {
            val resId = when (settings.resolution) {
                ResolutionPreset.NATIVE -> R.id.chipResNative
                ResolutionPreset.P1080 -> R.id.chipRes1080p
                ResolutionPreset.P720 -> R.id.chipRes720p
            }
            settingsUi.resolutionChipGroup.check(resId)

            settingsUi.fpsChipGroup.check(
                if (settings.frameRate == 60) R.id.chipFps60 else R.id.chipFps30
            )

            val bitrateId = when (settings.bitrateMbps) {
                4 -> R.id.chipBitrate4
                12 -> R.id.chipBitrate12
                16 -> R.id.chipBitrate16
                else -> R.id.chipBitrate8
            }
            settingsUi.bitrateChipGroup.check(bitrateId)

            val countdownId = when (settings.countdownSeconds) {
                0 -> R.id.chipCountdown0
                5 -> R.id.chipCountdown5
                else -> R.id.chipCountdown3
            }
            settingsUi.countdownChipGroup.check(countdownId)

            if (settingsUi.minimizeOnStartSwitch.isChecked != settings.minimizeOnStart) {
                settingsUi.minimizeOnStartSwitch.isChecked = settings.minimizeOnStart
            }
        } finally {
            suppressSettingsCallbacks = false
        }
    }

    private fun startCaptureFlow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (granted) {
                requestCapturePermission()
            } else {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        } else {
            requestCapturePermission()
        }
    }

    private fun requestCapturePermission() {
        val manager = getSystemService(MediaProjectionManager::class.java) ?: return
        mediaProjectionLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun playVideo(video: RecordedVideo) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(video.uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, getString(R.string.playback_chooser_title))
        runCatching { startActivity(chooser) }.onFailure {
            showSnackbar(getString(R.string.error_no_video_player))
        }
    }

    private fun shareVideo(video: RecordedVideo) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, video.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(Intent.createChooser(intent, getString(R.string.share_chooser_title))) }
    }

    private fun confirmDeleteVideo(video: RecordedVideo) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.dialog_delete_title)
            .setMessage(getString(R.string.dialog_delete_message, video.displayName))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                viewModel.deleteRecording(video) {
                    showSnackbar(getString(R.string.error_delete_failed))
                }
            }
            .show()
    }

    private fun showSnackbar(message: String) {
        Snackbar.make(binding.snackbarAnchor, message, Snackbar.LENGTH_SHORT).show()
    }

    companion object {
        private const val KEY_DESTINATION = "selected_destination"
    }
}
