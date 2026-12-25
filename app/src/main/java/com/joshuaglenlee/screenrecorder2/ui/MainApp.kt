package com.joshuaglenlee.screenrecorder2.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.joshuaglenlee.screenrecorder2.R
import com.joshuaglenlee.screenrecorder2.model.RecordedVideo
import com.joshuaglenlee.screenrecorder2.model.RecordingEvent
import com.joshuaglenlee.screenrecorder2.ui.screens.LibraryScreen
import com.joshuaglenlee.screenrecorder2.ui.screens.RecorderScreen
import com.joshuaglenlee.screenrecorder2.ui.screens.SettingsScreen
import com.joshuaglenlee.screenrecorder2.viewmodel.ScreenRecorderViewModel
import kotlinx.coroutines.launch

enum class AppDestination(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
) {
    RECORD(
        labelRes = R.string.nav_record,
        selectedIcon = Icons.Rounded.FiberManualRecord,
        unselectedIcon = Icons.Rounded.FiberManualRecord,
        testTag = "nav_record",
    ),
    LIBRARY(
        labelRes = R.string.nav_library,
        selectedIcon = Icons.Rounded.VideoLibrary,
        unselectedIcon = Icons.Outlined.VideoLibrary,
        testTag = "nav_library",
    ),
    SETTINGS(
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_settings",
    ),
}

@Composable
fun MainApp(
    onMoveToBackground: () -> Unit,
    viewModel: ScreenRecorderViewModel = viewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val recordingState by viewModel.recordingState.collectAsStateWithLifecycle()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val isLoadingLibrary by viewModel.isLoadingLibrary.collectAsStateWithLifecycle()
    val previewDimensions by viewModel.previewDimensions.collectAsStateWithLifecycle()

    var currentDestination by rememberSaveable { mutableStateOf(AppDestination.RECORD) }

    BackHandler(enabled = currentDestination != AppDestination.RECORD) {
        currentDestination = AppDestination.RECORD
    }

    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            viewModel.startRecordingWithOptionalCountdown(
                resultCode = result.resultCode,
                resultData = data,
                onRecordingStarted = {
                    if (settings.minimizeOnStart) {
                        onMoveToBackground()
                    }
                },
            )
        } else {
            scope.launch {
                snackbarHostState.showSnackbar(
                    context.getString(R.string.status_permission_denied)
                )
            }
        }
    }

    val requestCapturePermission: () -> Unit = {
        val manager = context.getSystemService(MediaProjectionManager::class.java)
        if (manager != null) {
            mediaProjectionLauncher.launch(manager.createScreenCaptureIntent())
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        // Proceed regardless of grant state; Android 15+ still exposes the system Stop chip.
        requestCapturePermission()
    }

    val startCaptureFlow: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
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

    LaunchedEffect(Unit) {
        viewModel.refreshPreviewDimensions()
        viewModel.events.collect { event ->
            when (event) {
                is RecordingEvent.Saved -> {
                    val messageRes = if (event.isScopedMediaStore) {
                        R.string.status_saved
                    } else {
                        R.string.status_saved_local
                    }
                    snackbarHostState.showSnackbar(context.getString(messageRes))
                }
                is RecordingEvent.Error -> {
                    snackbarHostState.showSnackbar(event.message)
                }
            }
        }
    }

    val playVideo: (RecordedVideo) -> Unit = { video ->
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(video.uri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, context.getString(R.string.playback_chooser_title))
        runCatching { context.startActivity(chooser) }.onFailure {
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.error_no_video_player))
            }
        }
    }

    val shareVideo: (RecordedVideo) -> Unit = { video ->
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, video.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, context.getString(R.string.share_chooser_title))
        runCatching { context.startActivity(chooser) }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        AppDestination.entries.forEach { dest ->
                            val selected = currentDestination == dest
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentDestination = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                },
                                label = { Text(text = stringResource(dest.labelRes)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag(dest.testTag),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        AppDestination.entries.forEach { dest ->
                            val selected = currentDestination == dest
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentDestination = dest },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                },
                                label = { Text(text = stringResource(dest.labelRes)) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag(dest.testTag),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (currentDestination) {
                        AppDestination.RECORD -> RecorderScreen(
                            recordingState = recordingState,
                            settings = settings,
                            previewDimensions = previewDimensions,
                            onStartClick = startCaptureFlow,
                            onStopClick = viewModel::stopRecording,
                            onCancelCountdown = viewModel::cancelCountdown,
                            onOpenSettings = { currentDestination = AppDestination.SETTINGS },
                        )
                        AppDestination.LIBRARY -> LibraryScreen(
                            recordings = recordings,
                            isLoading = isLoadingLibrary,
                            loadThumbnail = viewModel::loadThumbnail,
                            onRefresh = viewModel::refreshRecordings,
                            onPlay = playVideo,
                            onShare = shareVideo,
                            onDeleteConfirm = { video ->
                                viewModel.deleteRecording(video) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.error_delete_failed)
                                        )
                                    }
                                }
                            },
                            onGoToRecorder = { currentDestination = AppDestination.RECORD },
                        )
                        AppDestination.SETTINGS -> SettingsScreen(
                            settings = settings,
                            onResolutionChange = viewModel::updateResolution,
                            onFrameRateChange = viewModel::updateFrameRate,
                            onBitrateChange = viewModel::updateBitrateMbps,
                            onCountdownChange = viewModel::updateCountdownSeconds,
                            onMinimizeOnStartChange = viewModel::updateMinimizeOnStart,
                        )
                    }
                }
            }
        }
    }
}
