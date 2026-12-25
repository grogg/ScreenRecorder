package com.joshuaglenlee.screenrecorder2.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.joshuaglenlee.screenrecorder2.R

@Composable
fun RecordControlButton(
    isRecording: Boolean,
    isBusy: Boolean,
    isCountdown: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val contentDesc = stringResource(
        when {
            isRecording -> R.string.cd_stop_button
            isCountdown -> R.string.cd_cancel_countdown
            else -> R.string.cd_record_button
        }
    )

    val outerColor by animateColorAsState(
        targetValue = if (isRecording) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outline
        },
        animationSpec = tween(220),
        label = "record_ring_color",
    )

    val innerSize by animateDpAsState(
        targetValue = if (isRecording) 34.dp else 64.dp,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 420f),
        label = "record_inner_size",
    )

    val innerCorner by animateDpAsState(
        targetValue = if (isRecording) 8.dp else 32.dp,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 420f),
        label = "record_inner_corner",
    )

    val infiniteTransition = rememberInfiniteTransition(label = "record_pulse")
    val pulseFraction by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "pulse_fraction",
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(136.dp)
            .testTag(if (isRecording) "stop_record_button" else "start_record_button")
            .semantics { contentDescription = contentDesc },
    ) {
        if (isRecording) {
            Canvas(modifier = Modifier.size(136.dp)) {
                val baseRadius = 46.dp.toPx()
                val expandedRadius = baseRadius + 20.dp.toPx() * pulseFraction
                val alpha = (1f - pulseFraction) * 0.45f
                drawCircle(
                    color = primaryColor.copy(alpha = alpha),
                    radius = expandedRadius,
                    style = Stroke(width = 3.dp.toPx()),
                )
            }
        }

        Canvas(modifier = Modifier.size(92.dp)) {
            drawCircle(
                color = outerColor,
                radius = size.minDimension / 2f,
                style = Stroke(width = 4.dp.toPx()),
            )
            drawCircle(
                color = surfaceHigh.copy(alpha = 0.6f),
                radius = (size.minDimension / 2f) - 4.dp.toPx(),
            )
        }

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(80.dp)
                .clip(CircleShape)
                .clickable(
                    enabled = !isBusy,
                    role = Role.Button,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(bounded = true),
                    onClick = onClick,
                ),
        ) {
            if (isBusy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(36.dp),
                    color = primaryColor,
                    strokeWidth = 3.dp,
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(innerSize)
                        .clip(RoundedCornerShape(innerCorner))
                        .background(
                            if (isCountdown) MaterialTheme.colorScheme.onSurfaceVariant
                            else primaryColor
                        ),
                )
            }
        }
    }
}
