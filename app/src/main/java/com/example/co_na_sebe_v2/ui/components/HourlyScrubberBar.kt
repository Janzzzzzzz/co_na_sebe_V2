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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.co_na_sebe_v2.domain.evaluator.WeatherEvaluator
import com.example.co_na_sebe_v2.domain.model.EvaluatedHourWeather
import com.example.co_na_sebe_v2.domain.model.ResolvedCommuteWindow
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class RangeThumb {
    START,
    END,
}

/**
 * Formats the active range readout for Detailed portrait and landscape headers without redundant
 * `+Xh → +Yh` offset prefixes:
 * - Single hour at Now: `Now · 14:00`
 * - Single future hour: `20:00`
 * - Multi-hour range: `23:00 – 06:00 · 7h`
 */
fun formatRangeHeaderLabel(
    hours: List<EvaluatedHourWeather>,
    startHour: Int,
    endHour: Int,
): String {
    val startClock = hours.getOrNull(startHour)?.hourLabel ?: "—:—"
    val endClock = hours.getOrNull(endHour)?.hourLabel ?: "—:—"
    return when {
        startHour == endHour && startHour == 0 -> "Now · $startClock"
        startHour == endHour -> startClock
        else -> {
            val duration = (endHour - startHour).coerceAtLeast(0)
            "$startClock – $endClock · ${duration}h"
        }
    }
}

/**
 * Concise duration label for Minimal display mode (always anchored at Now / 0h):
 * - `0` -> `"Now"`
 * - `5` -> `"+5h"`
 */
fun formatMinimalDurationLabel(endHour: Int): String = if (endHour <= 0) "Now" else "+${endHour}h"

private fun formatCompactClockRange(
    hours: List<EvaluatedHourWeather>,
    startHour: Int,
    endHour: Int,
): String {
    val startClock = hours.getOrNull(startHour)?.hourLabel ?: "—:—"
    val endClock = hours.getOrNull(endHour)?.hourLabel ?: "—:—"
    return when {
        startHour == endHour && startHour == 0 -> "Now"
        startHour == endHour -> startClock
        else -> "$startClock–$endClock"
    }
}

private fun formatCompactDurationSubtitle(
    hours: List<EvaluatedHourWeather>,
    startHour: Int,
    endHour: Int,
): String {
    val startClock = hours.getOrNull(startHour)?.hourLabel ?: "—:—"
    return when {
        startHour == endHour && startHour == 0 -> startClock
        startHour == endHour -> "1h"
        else -> "${(endHour - startHour).coerceAtLeast(0)}h"
    }
}

/**
 * Horizontal two-thumb range slider (`startHour..endHour`, `0` = Now to `24` = +24h) for portrait.
 * Lives in its own surface container completely isolated from the 3D stage touch rotation area.
 */
@Composable
fun HourlyScrubberBar(
    hours: List<EvaluatedHourWeather>,
    selectedStartHour: Int,
    selectedEndHour: Int,
    onSelectHourRange: (startHour: Int, endHour: Int) -> Unit,
    onRangeSelectionFinished: () -> Unit,
    modifier: Modifier = Modifier,
    minimal: Boolean = false,
    resolvedCommuteWindow: ResolvedCommuteWindow? = null,
    isCommuteWindowActive: Boolean = false,
    onResetToCommuteWindow: (() -> Unit)? = null,
) {
    val view = LocalView.current
    val maxIndex = minOf(
        (hours.size - 1).coerceAtLeast(1),
        WeatherEvaluator.MAX_HORIZON_HOUR,
    )
    val showCommuteSegment = isCommuteWindowActive && resolvedCommuteWindow != null
    val clampedStart = if (minimal && !showCommuteSegment) 0 else selectedStartHour.coerceIn(0, maxIndex)
    val clampedEnd = selectedEndHour.coerceIn(clampedStart, maxIndex)

    val currentMaxIndex by rememberUpdatedState(maxIndex)
    val currentStart by rememberUpdatedState(clampedStart)
    val currentEnd by rememberUpdatedState(clampedEnd)
    val currentIsMinimal by rememberUpdatedState(minimal)
    val latestOnSelectRange by rememberUpdatedState(onSelectHourRange)
    val latestOnFinished by rememberUpdatedState(onRangeSelectionFinished)

    var draggingThumb by remember { mutableStateOf<RangeThumb?>(null) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val thumbHaloColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
    val thumbRingColor = if (minimal) {
        MaterialTheme.colorScheme.background
    } else {
        MaterialTheme.colorScheme.surface
    }
    val inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val activeTickColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.58f)
    val inactiveTickColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f)

    val headerLabel = when {
        showCommuteSegment && minimal -> resolvedCommuteWindow.displayLabel
        showCommuteSegment -> "Commute · ${resolvedCommuteWindow.displayLabel}"
        minimal -> formatMinimalDurationLabel(clampedEnd)
        else -> formatRangeHeaderLabel(hours, clampedStart, clampedEnd)
    }
    val showResetChip = resolvedCommuteWindow?.isRecurringCommute == true &&
        !isCommuteWindowActive &&
        onResetToCommuteWindow != null

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = if (minimal) {
                    "Forecast duration slider"
                } else {
                    "Forecast time range slider"
                }
                stateDescription = headerLabel
            },
        shape = if (minimal) RectangleShape else RoundedCornerShape(28.dp),
        color = if (minimal) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = if (minimal) 0.dp else 1.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = if (minimal) 12.dp else 20.dp,
                    vertical = if (minimal) 6.dp else 14.dp,
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp),
                horizontalArrangement = if (minimal && !showResetChip) {
                    Arrangement.Center
                } else {
                    Arrangement.SpaceBetween
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = headerLabel,
                    style = if (minimal) {
                        MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium)
                    } else {
                        MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    },
                    color = if (showCommuteSegment && !minimal) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (showResetChip) {
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        onClick = { onResetToCommuteWindow() },
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = "↺ Commute",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            // Horizontal two-thumb track (left = 0 / Now, right = maxIndex / +24h)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val activePointerId = down.id
                            val thumbPadPx = 16.dp.toPx()
                            val stackedSlopPx = 24.dp.toPx()
                            val directionThresholdPx = 4.dp.toPx()

                            fun trackWidthPx(): Float = (size.width - thumbPadPx * 2f).coerceAtLeast(1f)

                            fun xForIndex(index: Int): Float {
                                val fraction = if (currentMaxIndex > 0) {
                                    index.toFloat() / currentMaxIndex.toFloat()
                                } else {
                                    0f
                                }
                                return thumbPadPx + fraction * trackWidthPx()
                            }

                            fun indexFromX(x: Float): Int {
                                val fraction = ((x - thumbPadPx) / trackWidthPx()).coerceIn(0f, 1f)
                                return (fraction * currentMaxIndex)
                                    .roundToInt()
                                    .coerceIn(0, currentMaxIndex)
                            }

                            var lastStart = if (currentIsMinimal) 0 else currentStart
                            var lastEnd = currentEnd
                            val startX = xForIndex(lastStart)
                            val endX = xForIndex(lastEnd)
                            val downX = down.position.x
                            val downIndex = indexFromX(downX)

                            var activeThumb: RangeThumb? = if (currentIsMinimal) {
                                RangeThumb.END
                            } else if (lastStart == lastEnd) {
                                when {
                                    abs(downX - startX) <= stackedSlopPx -> null
                                    downIndex > lastEnd -> RangeThumb.END
                                    downIndex < lastStart -> RangeThumb.START
                                    else -> null
                                }
                            } else {
                                val distStart = abs(downX - startX)
                                val distEnd = abs(downX - endX)
                                when {
                                    distStart < distEnd -> RangeThumb.START
                                    distEnd < distStart -> RangeThumb.END
                                    downIndex <= lastStart -> RangeThumb.START
                                    else -> RangeThumb.END
                                }
                            }

                            draggingThumb = activeThumb ?: RangeThumb.END

                            fun applyThumbPosition(thumb: RangeThumb, targetIndex: Int) {
                                when (thumb) {
                                    RangeThumb.START -> {
                                        val nextStart = targetIndex.coerceIn(0, lastEnd)
                                        if (nextStart != lastStart) {
                                            lastStart = nextStart
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            latestOnSelectRange(lastStart, lastEnd)
                                        }
                                    }

                                    RangeThumb.END -> {
                                        val anchorStart = if (currentIsMinimal) 0 else lastStart
                                        val nextEnd = targetIndex.coerceIn(anchorStart, currentMaxIndex)
                                        if (nextEnd != lastEnd || lastStart != anchorStart) {
                                            lastStart = anchorStart
                                            lastEnd = nextEnd
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            latestOnSelectRange(lastStart, lastEnd)
                                        }
                                    }
                                }
                            }

                            if (activeThumb != null) {
                                applyThumbPosition(activeThumb, downIndex)
                            }
                            down.consume()

                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == activePointerId }
                                    if (change == null || !change.pressed) {
                                        break
                                    }
                                    val curX = change.position.x
                                    val curIndex = indexFromX(curX)

                                    if (activeThumb == null) {
                                        val deltaX = curX - downX
                                        activeThumb = when {
                                            curIndex > lastEnd || deltaX >= directionThresholdPx -> {
                                                if (lastEnd < currentMaxIndex) RangeThumb.END else RangeThumb.START
                                            }

                                            curIndex < lastStart || deltaX <= -directionThresholdPx -> {
                                                if (lastStart > 0) RangeThumb.START else RangeThumb.END
                                            }

                                            else -> null
                                        }
                                        if (activeThumb != null) {
                                            draggingThumb = activeThumb
                                        }
                                    }

                                    activeThumb?.let { thumb ->
                                        applyThumbPosition(thumb, curIndex)
                                    }
                                    change.consume()
                                }
                            } finally {
                                draggingThumb = null
                                latestOnFinished()
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val thumbPad = 16.dp.toPx()
                    val trackHeight = 6.dp.toPx()
                    val centerY = size.height / 2f
                    val leftX = thumbPad
                    val rightX = (size.width - thumbPad).coerceAtLeast(leftX + 1f)
                    val trackWidth = rightX - leftX

                    val startFraction = if (maxIndex > 0) clampedStart.toFloat() / maxIndex.toFloat() else 0f
                    val endFraction = if (maxIndex > 0) clampedEnd.toFloat() / maxIndex.toFloat() else 0f
                    val startX = leftX + startFraction * trackWidth
                    val endX = leftX + endFraction * trackWidth

                    // Full inactive track
                    drawRoundRect(
                        color = inactiveTrackColor,
                        topLeft = Offset(leftX, centerY - trackHeight / 2f),
                        size = Size(trackWidth, trackHeight),
                        cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
                    )

                    // Highlighted active segment strictly between startHour and endHour
                    val activeWidth = (endX - startX).coerceAtLeast(0f)
                    if (activeWidth > 0f) {
                        drawRoundRect(
                            color = primaryColor,
                            topLeft = Offset(startX, centerY - trackHeight / 2f),
                            size = Size(activeWidth, trackHeight),
                            cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
                        )
                    }

                    // Hourly step ticks (major ticks at 0, +6h, +12h, +18h, +24h)
                    for (step in 0..maxIndex) {
                        val stepFraction = step.toFloat() / maxIndex.toFloat()
                        val x = leftX + stepFraction * trackWidth
                        val isInRange = step in clampedStart..clampedEnd
                        val isMajor = step == 0 || step == maxIndex || step % 6 == 0
                        drawCircle(
                            color = if (isInRange) activeTickColor else inactiveTickColor,
                            radius = if (isMajor) 2.2.dp.toPx() else 1.2.dp.toPx(),
                            center = Offset(x, centerY),
                        )
                    }

                    drawRangeThumbs(
                        startCenter = Offset(startX, centerY),
                        endCenter = Offset(endX, centerY),
                        isSinglePoint = (minimal && !showCommuteSegment) || clampedStart == clampedEnd,
                        draggingThumb = draggingThumb,
                        primaryColor = primaryColor,
                        thumbRingColor = thumbRingColor,
                        thumbHaloColor = thumbHaloColor,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (minimal) 4.dp else 0.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val ticks = if (minimal) {
                    listOf("Now", "+24h")
                } else {
                    listOf("Now", "+6h", "+12h", "+18h", "+24h")
                }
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
 * Vertical two-thumb range slider (`startHour..endHour`, bottom = Now, top = +24h) for landscape.
 * Touch handling is strictly contained in this left-column surface so scrubbing either thumb
 * never interferes with the 3D character viewport on the right.
 */
@Composable
fun VerticalHourlyScrubberBar(
    hours: List<EvaluatedHourWeather>,
    selectedStartHour: Int,
    selectedEndHour: Int,
    onSelectHourRange: (startHour: Int, endHour: Int) -> Unit,
    onRangeSelectionFinished: () -> Unit,
    modifier: Modifier = Modifier,
    minimal: Boolean = false,
    resolvedCommuteWindow: ResolvedCommuteWindow? = null,
    isCommuteWindowActive: Boolean = false,
    onResetToCommuteWindow: (() -> Unit)? = null,
) {
    val view = LocalView.current
    val maxIndex = minOf(
        (hours.size - 1).coerceAtLeast(1),
        WeatherEvaluator.MAX_HORIZON_HOUR,
    )
    val showCommuteSegment = isCommuteWindowActive && resolvedCommuteWindow != null
    val clampedStart = if (minimal && !showCommuteSegment) 0 else selectedStartHour.coerceIn(0, maxIndex)
    val clampedEnd = selectedEndHour.coerceIn(clampedStart, maxIndex)

    val currentMaxIndex by rememberUpdatedState(maxIndex)
    val currentStart by rememberUpdatedState(clampedStart)
    val currentEnd by rememberUpdatedState(clampedEnd)
    val currentIsMinimal by rememberUpdatedState(minimal)
    val latestOnSelectRange by rememberUpdatedState(onSelectHourRange)
    val latestOnFinished by rememberUpdatedState(onRangeSelectionFinished)

    var draggingThumb by remember { mutableStateOf<RangeThumb?>(null) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val thumbHaloColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
    val thumbRingColor = if (minimal) {
        MaterialTheme.colorScheme.background
    } else {
        MaterialTheme.colorScheme.surface
    }
    val inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val activeTickColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.58f)
    val inactiveTickColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f)

    val fullRangeDescription = when {
        showCommuteSegment -> resolvedCommuteWindow.displayLabel
        minimal -> formatMinimalDurationLabel(clampedEnd)
        else -> formatRangeHeaderLabel(hours, clampedStart, clampedEnd)
    }
    val showResetAction = resolvedCommuteWindow?.isRecurringCommute == true &&
        !isCommuteWindowActive &&
        onResetToCommuteWindow != null

    Surface(
        modifier = modifier
            .semantics {
                contentDescription = if (minimal) {
                    "Forecast duration slider"
                } else {
                    "Forecast time range slider"
                }
                stateDescription = fullRangeDescription
            },
        shape = RoundedCornerShape(28.dp),
        color = if (minimal) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = if (minimal) 0.dp else 1.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Compact active range readout with fixed heights so switching between single-hour,
            // range, and commute text never shifts the vertical track.
            val topLineText = when {
                showCommuteSegment && minimal -> {
                    val rangeShort =
                        "${resolvedCommuteWindow.effectiveStartHourOfDay}–${resolvedCommuteWindow.effectiveEndHourOfDay}h"
                    if (resolvedCommuteWindow.isTomorrow) "Tmrw $rangeShort" else rangeShort
                }

                showCommuteSegment -> {
                    if (resolvedCommuteWindow.isTomorrow) "Tomorrow" else "Commute"
                }

                minimal -> formatMinimalDurationLabel(clampedEnd)
                else -> formatCompactClockRange(hours, clampedStart, clampedEnd)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(20.dp)
                    .then(
                        if (showResetAction) {
                            Modifier.clickable { onResetToCommuteWindow() }
                        } else {
                            Modifier
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (showResetAction && minimal) "↺ $topLineText" else topLineText,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = if (minimal && !showResetAction) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!minimal) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(16.dp)
                        .then(
                            if (showResetAction) {
                                Modifier.clickable { onResetToCommuteWindow() }
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = when {
                            showCommuteSegment -> resolvedCommuteWindow.timeRangeLabel
                            showResetAction -> "↺ Commute"
                            else -> formatCompactDurationSubtitle(hours, clampedStart, clampedEnd)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (showResetAction) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            Text(
                text = "+24h",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )

            // Full-height interactive vertical range track (bottom = 0 / Now, top = maxIndex / +24h)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .width(60.dp)
                    .padding(vertical = 4.dp)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val activePointerId = down.id
                            val thumbPadPx = 16.dp.toPx()
                            val stackedSlopPx = 24.dp.toPx()
                            val directionThresholdPx = 4.dp.toPx()

                            fun trackHeightPx(): Float = (size.height - thumbPadPx * 2f).coerceAtLeast(1f)

                            fun yForIndex(index: Int): Float {
                                val fraction = if (currentMaxIndex > 0) {
                                    index.toFloat() / currentMaxIndex.toFloat()
                                } else {
                                    0f
                                }
                                val bottomY = (size.height - thumbPadPx).coerceAtLeast(thumbPadPx + 1f)
                                return bottomY - fraction * trackHeightPx()
                            }

                            fun indexFromY(y: Float): Int {
                                val fractionFromTop = ((y - thumbPadPx) / trackHeightPx()).coerceIn(0f, 1f)
                                val fractionFromBottom = 1f - fractionFromTop
                                return (fractionFromBottom * currentMaxIndex)
                                    .roundToInt()
                                    .coerceIn(0, currentMaxIndex)
                            }

                            var lastStart = if (currentIsMinimal) 0 else currentStart
                            var lastEnd = currentEnd
                            val startY = yForIndex(lastStart)
                            val endY = yForIndex(lastEnd)
                            val downY = down.position.y
                            val downIndex = indexFromY(downY)

                            var activeThumb: RangeThumb? = if (currentIsMinimal) {
                                RangeThumb.END
                            } else if (lastStart == lastEnd) {
                                when {
                                    abs(downY - startY) <= stackedSlopPx -> null
                                    downIndex > lastEnd -> RangeThumb.END
                                    downIndex < lastStart -> RangeThumb.START
                                    else -> null
                                }
                            } else {
                                val distStart = abs(downY - startY)
                                val distEnd = abs(downY - endY)
                                when {
                                    distStart < distEnd -> RangeThumb.START
                                    distEnd < distStart -> RangeThumb.END
                                    downIndex <= lastStart -> RangeThumb.START
                                    else -> RangeThumb.END
                                }
                            }

                            draggingThumb = activeThumb ?: RangeThumb.END

                            fun applyThumbPosition(thumb: RangeThumb, targetIndex: Int) {
                                when (thumb) {
                                    RangeThumb.START -> {
                                        val nextStart = targetIndex.coerceIn(0, lastEnd)
                                        if (nextStart != lastStart) {
                                            lastStart = nextStart
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            latestOnSelectRange(lastStart, lastEnd)
                                        }
                                    }

                                    RangeThumb.END -> {
                                        val anchorStart = if (currentIsMinimal) 0 else lastStart
                                        val nextEnd = targetIndex.coerceIn(anchorStart, currentMaxIndex)
                                        if (nextEnd != lastEnd || lastStart != anchorStart) {
                                            lastStart = anchorStart
                                            lastEnd = nextEnd
                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                            latestOnSelectRange(lastStart, lastEnd)
                                        }
                                    }
                                }
                            }

                            if (activeThumb != null) {
                                applyThumbPosition(activeThumb, downIndex)
                            }
                            down.consume()

                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == activePointerId }
                                    if (change == null || !change.pressed) {
                                        break
                                    }
                                    val curY = change.position.y
                                    val curIndex = indexFromY(curY)

                                    if (activeThumb == null) {
                                        // Upward drag (smaller y) increases hour index; downward decreases
                                        val deltaUp = downY - curY
                                        activeThumb = when {
                                            curIndex > lastEnd || deltaUp >= directionThresholdPx -> {
                                                if (lastEnd < currentMaxIndex) RangeThumb.END else RangeThumb.START
                                            }

                                            curIndex < lastStart || deltaUp <= -directionThresholdPx -> {
                                                if (lastStart > 0) RangeThumb.START else RangeThumb.END
                                            }

                                            else -> null
                                        }
                                        if (activeThumb != null) {
                                            draggingThumb = activeThumb
                                        }
                                    }

                                    activeThumb?.let { thumb ->
                                        applyThumbPosition(thumb, curIndex)
                                    }
                                    change.consume()
                                }
                            } finally {
                                draggingThumb = null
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

                    val startFraction = if (maxIndex > 0) clampedStart.toFloat() / maxIndex.toFloat() else 0f
                    val endFraction = if (maxIndex > 0) clampedEnd.toFloat() / maxIndex.toFloat() else 0f
                    val startY = bottomY - startFraction * trackHeight
                    val endY = bottomY - endFraction * trackHeight

                    // Full inactive track
                    drawRoundRect(
                        color = inactiveTrackColor,
                        topLeft = Offset(centerX - trackWidth / 2f, topY),
                        size = Size(trackWidth, trackHeight),
                        cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f),
                    )

                    // Highlighted active range strictly between startHour (lower) and endHour (upper)
                    val activeHeight = (startY - endY).coerceAtLeast(0f)
                    if (activeHeight > 0f) {
                        drawRoundRect(
                            color = primaryColor,
                            topLeft = Offset(centerX - trackWidth / 2f, endY),
                            size = Size(trackWidth, activeHeight),
                            cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f),
                        )
                    }

                    // Hourly step ticks (major ticks at 0, +6h, +12h, +18h, +24h)
                    for (step in 0..maxIndex) {
                        val stepFraction = step.toFloat() / maxIndex.toFloat()
                        val y = bottomY - stepFraction * trackHeight
                        val isInRange = step in clampedStart..clampedEnd
                        val isMajor = step == 0 || step == maxIndex || step % 6 == 0
                        drawCircle(
                            color = if (isInRange) activeTickColor else inactiveTickColor,
                            radius = if (isMajor) 2.2.dp.toPx() else 1.2.dp.toPx(),
                            center = Offset(centerX, y),
                        )
                    }

                    drawRangeThumbs(
                        startCenter = Offset(centerX, startY),
                        endCenter = Offset(centerX, endY),
                        isSinglePoint = (minimal && !showCommuteSegment) || clampedStart == clampedEnd,
                        draggingThumb = draggingThumb,
                        primaryColor = primaryColor,
                        thumbRingColor = thumbRingColor,
                        thumbHaloColor = thumbHaloColor,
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

/**
 * Draws the two distinct Material 3 thumbs:
 * - Start thumb: crisp outlined primary ring with surface center (departure / start of window)
 * - End thumb: solid primary circle with surface halo ring (return / end of window)
 * When [isSinglePoint] is true, draws a unified solid thumb until the user expands the range.
 */
private fun DrawScope.drawRangeThumbs(
    startCenter: Offset,
    endCenter: Offset,
    isSinglePoint: Boolean,
    draggingThumb: RangeThumb?,
    primaryColor: Color,
    thumbRingColor: Color,
    thumbHaloColor: Color,
) {
    val haloRadius = 19.dp.toPx()
    val outerRadius = 12.5.dp.toPx()
    val innerRadius = 9.5.dp.toPx()
    val startHoleRadius = 4.2.dp.toPx()

    fun drawStartThumb() {
        if (draggingThumb == RangeThumb.START) {
            drawCircle(color = thumbHaloColor, radius = haloRadius, center = startCenter)
        }
        drawCircle(color = thumbRingColor, radius = outerRadius, center = startCenter)
        drawCircle(color = primaryColor, radius = innerRadius, center = startCenter)
        drawCircle(color = thumbRingColor, radius = startHoleRadius, center = startCenter)
    }

    fun drawEndThumb() {
        if (draggingThumb == RangeThumb.END) {
            drawCircle(color = thumbHaloColor, radius = haloRadius, center = endCenter)
        }
        drawCircle(color = thumbRingColor, radius = outerRadius, center = endCenter)
        drawCircle(color = primaryColor, radius = innerRadius, center = endCenter)
    }

    if (isSinglePoint) {
        if (draggingThumb != null) {
            drawCircle(color = thumbHaloColor, radius = haloRadius, center = endCenter)
        }
        drawCircle(color = thumbRingColor, radius = outerRadius, center = endCenter)
        drawCircle(color = primaryColor, radius = innerRadius, center = endCenter)
    } else if (draggingThumb == RangeThumb.START) {
        drawEndThumb()
        drawStartThumb()
    } else {
        drawStartThumb()
        drawEndThumb()
    }
}
