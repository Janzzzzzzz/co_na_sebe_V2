package com.example.co_na_sebe_v2.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.co_na_sebe_v2.domain.model.EvaluatedHourWeather
import kotlin.math.roundToInt

/**
 * Minimalist bottom 1–24 hour forecast scrubber for portrait layout.
 * Lives in its own surface container completely decoupled from the 3D stage gesture area.
 */
@Composable
fun HourlyScrubberBar(
    hours: List<EvaluatedHourWeather>,
    selectedHourIndex: Int,
    onSelectHourIndex: (Int) -> Unit,
    onHourSelectionFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val maxIndex = (hours.size - 1).coerceAtLeast(1)
    val clampedIndex = selectedHourIndex.coerceIn(0, maxIndex)
    val currentHour = hours.getOrNull(clampedIndex)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val timeLabel = when {
                    currentHour == null -> "Now"
                    clampedIndex == 0 -> "Now · ${currentHour.hourLabel}"
                    else -> "Now – ${currentHour.hourLabel} (+${clampedIndex}h)"
                }
                Text(
                    text = timeLabel,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "Hour ${clampedIndex + 1} / ${maxIndex + 1}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Slider(
                value = clampedIndex.toFloat(),
                onValueChange = { raw ->
                    val next = raw.roundToInt().coerceIn(0, maxIndex)
                    if (next != clampedIndex) {
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        onSelectHourIndex(next)
                    }
                },
                onValueChangeFinished = onHourSelectionFinished,
                valueRange = 0f..maxIndex.toFloat(),
                steps = (maxIndex - 1).coerceAtLeast(0),
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                    activeTickColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.45f),
                    inactiveTickColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val ticks = listOf("Now", "+6h", "+12h", "+18h", "+24h")
                ticks.forEach { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * Vertical 1–24 hour forecast scrubber for landscape orientation.
 * Bottom = Now (index 0), Top = +24h (index maxIndex).
 * Touch handling is strictly contained in this left-column surface so scrubbing never interferes
 * with the 3D character viewport on the right.
 */
@Composable
fun VerticalHourlyScrubberBar(
    hours: List<EvaluatedHourWeather>,
    selectedHourIndex: Int,
    onSelectHourIndex: (Int) -> Unit,
    onHourSelectionFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val maxIndex = (hours.size - 1).coerceAtLeast(1)
    val clampedIndex = selectedHourIndex.coerceIn(0, maxIndex)
    val currentHour = hours.getOrNull(clampedIndex)

    val currentMaxIndex by rememberUpdatedState(maxIndex)
    val currentSelectedIndex by rememberUpdatedState(clampedIndex)
    val latestOnSelect by rememberUpdatedState(onSelectHourIndex)
    val latestOnFinished by rememberUpdatedState(onHourSelectionFinished)

    var isDragging by remember { mutableStateOf(false) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val thumbHaloColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
    val thumbRingColor = MaterialTheme.colorScheme.surface
    val inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val activeTickColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.55f)
    val inactiveTickColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.26f)

    Surface(
        modifier = modifier
            .semantics {
                contentDescription = "Forecast time window slider"
                stateDescription = if (clampedIndex == 0) {
                    "Now, ${currentHour?.hourLabel.orEmpty()}"
                } else {
                    "Plus $clampedIndex hours, ${currentHour?.hourLabel.orEmpty()}"
                }
            },
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
        tonalElevation = 2.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Compact current horizon readout (+Xh · HH:MM)
            Text(
                text = if (clampedIndex == 0) "Now" else "+${clampedIndex}h",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.primary,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
            Text(
                text = currentHour?.hourLabel ?: "—:—",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )

            Spacer(Modifier.height(8.dp))

            Text(
                text = "+24h",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )

            // Full-height interactive vertical track (bottom = 0 / Now, top = maxIndex / +24h)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .width(56.dp)
                    .padding(vertical = 4.dp)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            isDragging = true
                            val activePointerId = down.id
                            val thumbPadPx = 14.dp.toPx()

                            fun indexFromY(y: Float): Int {
                                val trackHeight = (size.height - thumbPadPx * 2f).coerceAtLeast(1f)
                                val fractionFromTop = ((y - thumbPadPx) / trackHeight).coerceIn(0f, 1f)
                                val fractionFromBottom = 1f - fractionFromTop
                                return (fractionFromBottom * currentMaxIndex)
                                    .roundToInt()
                                    .coerceIn(0, currentMaxIndex)
                            }

                            var lastEmitted = currentSelectedIndex
                            val initial = indexFromY(down.position.y)
                            if (initial != lastEmitted) {
                                lastEmitted = initial
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                latestOnSelect(initial)
                            }
                            down.consume()

                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == activePointerId }
                                    if (change == null || !change.pressed) {
                                        break
                                    }
                                    val next = indexFromY(change.position.y)
                                    if (next != lastEmitted) {
                                        lastEmitted = next
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        latestOnSelect(next)
                                    }
                                    change.consume()
                                }
                            } finally {
                                isDragging = false
                                latestOnFinished()
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(),
                ) {
                    val thumbPad = 14.dp.toPx()
                    val trackWidth = 6.dp.toPx()
                    val centerX = size.width / 2f
                    val topY = thumbPad
                    val bottomY = (size.height - thumbPad).coerceAtLeast(topY + 1f)
                    val trackHeight = bottomY - topY

                    val fraction = if (maxIndex > 0) clampedIndex.toFloat() / maxIndex.toFloat() else 0f
                    val thumbY = bottomY - fraction * trackHeight

                    // Inactive full track
                    drawRoundRect(
                        color = inactiveTrackColor,
                        topLeft = Offset(centerX - trackWidth / 2f, topY),
                        size = Size(trackWidth, trackHeight),
                        cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f),
                    )

                    // Active track from bottom (Now) up to selected horizon
                    val activeHeight = (bottomY - thumbY).coerceAtLeast(0f)
                    if (activeHeight > 0f) {
                        drawRoundRect(
                            color = primaryColor,
                            topLeft = Offset(centerX - trackWidth / 2f, thumbY),
                            size = Size(trackWidth, activeHeight),
                            cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f),
                        )
                    }

                    // Step tick dots (major ticks every 6h slightly larger)
                    for (step in 0..maxIndex) {
                        val stepFraction = step.toFloat() / maxIndex.toFloat()
                        val y = bottomY - stepFraction * trackHeight
                        val isActive = step <= clampedIndex
                        val isMajor = step == 0 || step == maxIndex || step % 6 == 0
                        drawCircle(
                            color = if (isActive) activeTickColor else inactiveTickColor,
                            radius = if (isMajor) 2.2.dp.toPx() else 1.3.dp.toPx(),
                            center = Offset(centerX, y),
                        )
                    }

                    // Pressed touch halo
                    if (isDragging) {
                        drawCircle(
                            color = thumbHaloColor,
                            radius = 18.dp.toPx(),
                            center = Offset(centerX, thumbY),
                        )
                    }

                    // Crisp Material 3 thumb
                    drawCircle(
                        color = thumbRingColor,
                        radius = 12.dp.toPx(),
                        center = Offset(centerX, thumbY),
                    )
                    drawCircle(
                        color = primaryColor,
                        radius = 9.5.dp.toPx(),
                        center = Offset(centerX, thumbY),
                    )
                }
            }

            Text(
                text = "Now",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}
