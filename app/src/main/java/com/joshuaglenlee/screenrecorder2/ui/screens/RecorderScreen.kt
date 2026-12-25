package com.joshuaglenlee.screenrecorder2.ui.screens

import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.joshuaglenlee.screenrecorder2.R
import com.joshuaglenlee.screenrecorder2.model.CaptureDimensions
import com.joshuaglenlee.screenrecorder2.model.FormatUtils
import com.joshuaglenlee.screenrecorder2.model.RecordingSettings
import com.joshuaglenlee.screenrecorder2.model.RecordingState
import com.joshuaglenlee.screenrecorder2.ui.components.RecordControlButton
import kotlinx.coroutines.delay

@Composable
fun RecorderScreen(
    recordingState: RecordingState,
    settings: RecordingSettings,
    previewDimensions: CaptureDimensions,
    onStartClick: () -> Unit,
    onStopClick: () -> Unit,
    onCancelCountdown: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isRecording = recordingState is RecordingState.Recording
    val isCountdown = recordingState is RecordingState.Countdown
    val isBusy = recordingState is RecordingState.Preparing || recordingState is RecordingState.Saving

    var elapsedSeconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(recordingState) {
        if (recordingState is RecordingState.Recording) {
            while (true) {
                elapsedSeconds = ((SystemClock.elapsedRealtime() - recordingState.startTimeElapsedMs) / 1000L)
                    .coerceAtLeast(0L)
                delay(250L)
            }
        } else {
            elapsedSeconds = 0L
        }
    }

    val glowColor = if (isRecording) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
    } else {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
    }

    val liveDotTransition = rememberInfiniteTransition(label = "live_dot")
    val liveDotAlpha by liveDotTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "live_dot_alpha",
    )

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp),
        ) {
            // Header row with app title and status pill
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.screen_title_recorder),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(R.string.spec_output_format),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isRecording) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isRecording) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier.testTag("recording_status_badge"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isRecording) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = liveDotAlpha)
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                ),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                if (isRecording) R.string.badge_live else R.string.badge_idle
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isRecording) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Studio viewfinder hero card with subtle radial glow
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                border = BorderStroke(
                    1.dp,
                    if (isRecording) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(glowColor, glowColor.copy(alpha = 0f)),
                                center = Offset(size.width / 2f, size.height * 0.45f),
                                radius = size.maxDimension * 0.65f,
                            ),
                            radius = size.maxDimension * 0.65f,
                            center = Offset(size.width / 2f, size.height * 0.45f),
                        )
                    },
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 32.dp),
                ) {
                    val activeDims = if (recordingState is RecordingState.Recording) {
                        "${recordingState.width}×${recordingState.height}"
                    } else {
                        "${previewDimensions.width}×${previewDimensions.height}"
                    }

                    val statusText = when (recordingState) {
                        RecordingState.Idle -> stringResource(R.string.status_ready)
                        is RecordingState.Countdown -> stringResource(
                            R.string.status_countdown,
                            recordingState.secondsRemaining,
                        )
                        RecordingState.Preparing -> stringResource(R.string.status_preparing)
                        is RecordingState.Recording -> stringResource(R.string.status_recording)
                        RecordingState.Saving -> stringResource(R.string.status_saving)
                    }

                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.titleSmall,
                        color = if (isRecording) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textAlign = TextAlign.Center,
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    AnimatedContent(
                        targetState = when (recordingState) {
                            is RecordingState.Countdown -> recordingState.secondsRemaining.toString()
                            is RecordingState.Recording -> FormatUtils.formatElapsed(elapsedSeconds)
                            else -> "00:00"
                        },
                        transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(150)) },
                        label = "timer_display",
                    ) { readout ->
                        Text(
                            text = readout,
                            style = MaterialTheme.typography.displayLarge,
                            color = if (isRecording || isCountdown) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                            },
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("recording_timer_text"),
                        )
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    if (isRecording && recordingState is RecordingState.Recording) {
                        val estSize = FormatUtils.formatFileSize(
                            FormatUtils.estimateBytes(elapsedSeconds, recordingState.bitrateMbps)
                        )
                        Text(
                            text = "${stringResource(R.string.metric_estimated_size)}: $estSize",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    } else {
                        Text(
                            text = activeDims,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    Text(
                        text = stringResource(
                            if (isRecording) R.string.hero_hint_recording else R.string.hero_hint_ready
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            // Primary tactile shutter control
            RecordControlButton(
                isRecording = isRecording,
                isBusy = isBusy,
                isCountdown = isCountdown,
                onClick = {
                    when {
                        isRecording -> onStopClick()
                        isCountdown -> onCancelCountdown()
                        else -> onStartClick()
                    }
                },
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = stringResource(
                    when {
                        isRecording -> R.string.action_stop_recording
                        isCountdown -> R.string.action_cancel_countdown
                        else -> R.string.action_start_recording
                    }
                ),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Spacer(modifier = Modifier.height(28.dp))

            // Live capture spec chips grid (tappable to jump to Settings)
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SpecTile(
                    icon = Icons.Rounded.AspectRatio,
                    label = stringResource(R.string.spec_resolution),
                    value = "${previewDimensions.width}×${previewDimensions.height}",
                    onClick = onOpenSettings,
                    modifier = Modifier.weight(1f),
                )
                SpecTile(
                    icon = Icons.Rounded.Speed,
                    label = stringResource(R.string.spec_framerate),
                    value = stringResource(R.string.settings_fps_value, settings.frameRate),
                    onClick = onOpenSettings,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                SpecTile(
                    icon = Icons.Rounded.Tune,
                    label = stringResource(R.string.spec_bitrate),
                    value = stringResource(R.string.settings_bitrate_value, settings.bitrateMbps),
                    onClick = onOpenSettings,
                    modifier = Modifier.weight(1f),
                )
                SpecTile(
                    icon = Icons.Rounded.Timer,
                    label = stringResource(R.string.spec_countdown),
                    value = if (settings.countdownSeconds == 0) {
                        stringResource(R.string.settings_countdown_off)
                    } else {
                        stringResource(R.string.settings_countdown_seconds, settings.countdownSeconds)
                    },
                    onClick = onOpenSettings,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SpecTile(
    icon: ImageVector,
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
