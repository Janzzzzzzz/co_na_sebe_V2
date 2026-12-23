package com.example.co_na_sebe_v2.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.co_na_sebe_v2.domain.evaluator.WeatherEvaluator
import com.example.co_na_sebe_v2.domain.model.EvaluatedHourWeather
import com.example.co_na_sebe_v2.domain.model.ResolvedCommuteWindow
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal enum class CircularThumb {
    START,
    END,
}

internal data class CircularDialLabels(
    val rangeText: String,
    val durationText: String,
)

/**
 * Maps a 24-hour clock hour (`0..23`) clockwise onto standard Canvas degrees where:
 * - `00` / `24` is at the top (12 o'clock = `-90°`)
 * - `06` is at the right (3 o'clock = `0°`)
 * - `12` is at the bottom (6 o'clock = `90°`)
 * - `18` is at the left (9 o'clock = `180°`)
 */
internal fun clockHourToAngleDegrees(clockHour: Int): Float {
    val normalized = ((clockHour % 24) + 24) % 24
    return (normalized * 15f) - 90f
}

/**
 * Converts a touch position relative to the circular dial [center] into the nearest snapped
 * whole-hour 24-hour clock value (`0..23`), where top = `0`, right = `6`, bottom = `12`, left = `18`.
 */
internal fun touchPointToClockHour(
    touchPoint: Offset,
    center: Offset,
): Int {
    val dx = touchPoint.x - center.x
    val dy = touchPoint.y - center.y
    val angleRad = atan2(dy.toDouble(), dx.toDouble())
    // Shift so -90° (12 o'clock / top) maps to 0°, increasing clockwise in [0, 360).
    val clockwiseDeg = ((Math.toDegrees(angleRad) + 90.0) % 360.0 + 360.0) % 360.0
    return ((clockwiseDeg / 15.0).roundToInt()) % 24
}

/**
 * Parses an `"HH:00"` hour label into its integer clock hour (`0..23`), returning `null` if invalid.
 */
internal fun parseClockHour(hourLabel: String?): Int? {
    val raw = hourLabel?.substringBefore(':')?.trim() ?: return null
    val parsed = raw.toIntOrNull() ?: return null
    return parsed.takeIf { it in 0..23 }
}

/**
 * Resolves dragging either [CircularThumb.START] or [CircularThumb.END] to [targetClockHour]
 * (`0..23`) against a rolling hourly forecast starting at [nowClockHour], supporting seamless
 * clockwise wraparound across midnight (`00:00`, e.g. `23:00 – 06:00` = `7h`).
 */
internal fun resolveClockThumbDrag(
    activeThumb: CircularThumb,
    targetClockHour: Int,
    nowClockHour: Int,
    currentStartIndex: Int,
    currentEndIndex: Int,
    maxAvailableIndex: Int,
): Pair<Int, Int> {
    if (maxAvailableIndex <= 0) return 0 to 0

    val targetClock = ((targetClockHour % 24) + 24) % 24
    val baseClock = ((nowClockHour % 24) + 24) % 24
    val safeStart = currentStartIndex.coerceIn(0, minOf(WeatherEvaluator.MAX_HORIZON_HOUR, maxAvailableIndex))
    val safeEnd = currentEndIndex.coerceIn(safeStart, maxAvailableIndex)
    val currentStartClock = (baseClock + safeStart) % 24
    val currentDuration = (safeEnd - safeStart).coerceIn(0, 24)
    val currentEndClock = (currentStartClock + currentDuration) % 24

    return when (activeThumb) {
        CircularThumb.END -> {
            val rawDuration = ((targetClock - currentStartClock) % 24 + 24) % 24
            val duration = if (rawDuration == 0 && currentDuration in 21..24) {
                24
            } else {
                rawDuration
            }
            val desiredEnd = safeStart + duration
            if (desiredEnd <= maxAvailableIndex) {
                safeStart to desiredEnd
            } else {
                safeStart to desiredEnd.coerceIn(safeStart, maxAvailableIndex)
            }
        }

        CircularThumb.START -> {
            val candidateStart = ((targetClock - baseClock) % 24 + 24) % 24
            val rawDuration = ((currentEndClock - targetClock) % 24 + 24) % 24
            val duration = if (rawDuration == 0 && currentDuration in 21..24) {
                24
            } else {
                rawDuration
            }
            val candidateEnd = candidateStart + duration
            if (candidateStart <= maxAvailableIndex && candidateEnd <= maxAvailableIndex) {
                candidateStart to candidateEnd
            } else {
                val clampedStart = candidateStart.coerceIn(0, safeEnd.coerceAtMost(maxAvailableIndex))
                clampedStart to safeEnd.coerceAtMost(maxAvailableIndex)
            }
        }
    }
}

/**
 * Formats the centered 24-hour range and duration labels shown inside the circular dial.
 * Never includes `+Xh → +Yh` offset prefixes or AM/PM strings.
 */
internal fun formatCircularDialLabels(
    hours: List<EvaluatedHourWeather>,
    startHour: Int,
    endHour: Int,
): CircularDialLabels {
    val startClock = hours.getOrNull(startHour)?.hourLabel ?: "—:—"
    val endClock = hours.getOrNull(endHour)?.hourLabel ?: "—:—"
    val duration = (endHour - startHour).coerceAtLeast(0)
    return when (duration) {
        0 -> CircularDialLabels(
            rangeText = startClock,
            durationText = if (startHour == 0) "Now" else "1h",
        )

        else -> CircularDialLabels(
            rangeText = "$startClock – $endClock",
            durationText = "${duration}h",
        )
    }
}

private fun polarToOffset(
    center: Offset,
    radius: Float,
    angleDegrees: Float,
): Offset {
    val rad = angleDegrees * (PI / 180.0)
    return Offset(
        x = center.x + (radius * cos(rad)).toFloat(),
        y = center.y + (radius * sin(rad)).toFloat(),
    )
}

/**
 * Compact clock-style 24-hour circular range slider used exclusively in `DETAILED` display mode.
 *
 * - Hours `00`..`24` run clockwise: `00` at top, `06` at right, `12` at bottom, `18` at left.
 * - Two draggable thumbs (`startHour` outlined ring, `endHour` solid dot) snap to whole-hour
 *   increments and wrap cleanly across midnight (`23:00 – 06:00`).
 * - Strictly clipped to [CircleShape] with bounded [diameter] so pointer events never leak into
 *   or block the 3D character viewport's rotation gesture above it.
 */
@Composable
fun Circular24HourRangeSlider(
    hours: List<EvaluatedHourWeather>,
    selectedStartHour: Int,
    selectedEndHour: Int,
    onSelectHourRange: (Int, Int) -> Unit,
    onRangeSelectionFinished: () -> Unit,
    modifier: Modifier = Modifier,
    diameter: Dp = 172.dp,
    resolvedCommuteWindow: ResolvedCommuteWindow? = null,
    isCommuteWindowActive: Boolean = false,
    onResetToCommuteWindow: () -> Unit = {},
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()

    val maxAvailableIndex = (hours.size - 1).coerceAtLeast(0)
    val safeStart = selectedStartHour.coerceIn(0, minOf(WeatherEvaluator.MAX_HORIZON_HOUR, maxAvailableIndex))
    val safeEnd = selectedEndHour.coerceIn(safeStart, maxAvailableIndex)
    val nowClockHour = parseClockHour(hours.firstOrNull()?.hourLabel) ?: 0

    val startClockHour = (nowClockHour + safeStart) % 24
    val durationHours = (safeEnd - safeStart).coerceIn(0, 24)
    val endClockHour = (startClockHour + durationHours) % 24

    val startAngleDeg = clockHourToAngleDegrees(startClockHour)
    val endAngleDeg = clockHourToAngleDegrees(endClockHour)
    val nowAngleDeg = clockHourToAngleDegrees(nowClockHour)

    val (rangeText, durationText) = formatCircularDialLabels(hours, safeStart, safeEnd)
    val showCommuteReset = resolvedCommuteWindow?.isRecurringCommute == true && !isCommuteWindowActive

    val currentStartState by rememberUpdatedState(safeStart)
    val currentEndState by rememberUpdatedState(safeEnd)
    val currentMaxIndexState by rememberUpdatedState(maxAvailableIndex)
    val currentNowClockState by rememberUpdatedState(nowClockHour)
    val currentOnSelectRange by rememberUpdatedState(onSelectHourRange)
    val currentOnFinished by rememberUpdatedState(onRangeSelectionFinished)

    var draggingThumb by remember { mutableStateOf<CircularThumb?>(null) }

    val colorScheme = MaterialTheme.colorScheme
    val trackColor = colorScheme.surfaceContainerHighest
    val activeArcColor = colorScheme.primary
    val thumbSurfaceColor = colorScheme.surface
    val onPrimaryColor = colorScheme.onPrimary
    val tickColor = colorScheme.outlineVariant.copy(alpha = 0.65f)
    val majorTickColor = colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    val nowDotColor = colorScheme.tertiary.copy(alpha = 0.7f)
    val isCompactDial = diameter <= 156.dp
    val cardinalLabelStyle = TextStyle(
        color = colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
        fontSize = when {
            diameter < 146.dp -> 8.5.sp
            isCompactDial -> 9.sp
            else -> 10.sp
        },
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum",
    )

    val trackInsetPx = with(density) { (if (isCompactDial) 12.dp else 15.dp).toPx() }
    val trackStrokePx = with(density) { (if (isCompactDial) 8.dp else 10.dp).toPx() }
    val thumbRadiusPx = with(density) { (if (isCompactDial) 7.5.dp else 9.dp).toPx() }
    val thumbHaloRadiusPx = with(density) { (if (isCompactDial) 12.dp else 15.dp).toPx() }
    val grabRadiusPx = with(density) { (if (isCompactDial) 28.dp else 34.dp).toPx() }
    val outerRingSlopPx = with(density) { (if (isCompactDial) 18.dp else 26.dp).toPx() }
    val innerRingSlopPx = with(density) { (if (isCompactDial) 24.dp else 30.dp).toPx() }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (showCommuteReset) {
            Surface(
                onClick = onResetToCommuteWindow,
                shape = CircleShape,
                color = colorScheme.secondaryContainer,
                contentColor = colorScheme.onSecondaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Reset to commute window",
                        modifier = Modifier.size(13.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Commute",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                    )
                }
            }
        }

        Surface(
            modifier = Modifier
                .size(diameter)
                .clip(CircleShape)
                .semantics {
                    contentDescription = "24-hour time range $rangeText, $durationText"
                },
            shape = CircleShape,
            color = colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, colorScheme.outlineVariant.copy(alpha = 0.45f)),
            tonalElevation = 1.dp,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(hours.size, nowClockHour) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            if (currentMaxIndexState <= 0) return@awaitEachGesture

                            val center = Offset(size.width / 2f, size.height / 2f)
                            val trackRadius = (minOf(size.width, size.height) / 2f - trackInsetPx)
                                .coerceAtLeast(1f)

                            var liveStart = currentStartState
                            var liveEnd = currentEndState
                            val baseClock = currentNowClockState
                            val initialStartClock = (baseClock + liveStart) % 24
                            val initialDuration = (liveEnd - liveStart).coerceIn(0, 24)
                            val initialEndClock = (initialStartClock + initialDuration) % 24

                            val startCenter = polarToOffset(
                                center = center,
                                radius = trackRadius,
                                angleDegrees = clockHourToAngleDegrees(initialStartClock),
                            )
                            val endCenter = polarToOffset(
                                center = center,
                                radius = trackRadius,
                                angleDegrees = clockHourToAngleDegrees(initialEndClock),
                            )

                            val distToStart = (down.position - startCenter).getDistance()
                            val distToEnd = (down.position - endCenter).getDistance()
                            val distFromCenter = (down.position - center).getDistance()
                            val outerDialRadius = minOf(size.width, size.height) / 2f

                            // Strictly honor circular dial bounds so corner touches never hijack gestures.
                            if (distFromCenter > outerDialRadius) {
                                return@awaitEachGesture
                            }

                            val isNearThumb = distToStart <= grabRadiusPx || distToEnd <= grabRadiusPx
                            val isOnRingBand = distFromCenter in
                                (trackRadius - innerRingSlopPx).coerceAtLeast(10f)..(trackRadius + outerRingSlopPx)

                            if (!isNearThumb && !isOnRingBand) {
                                return@awaitEachGesture
                            }

                            val stackedAtDown = initialStartClock == initialEndClock
                            var activeThumb: CircularThumb? = when {
                                stackedAtDown && isNearThumb -> null // Resolve on first drag direction
                                distToStart < distToEnd -> CircularThumb.START
                                else -> CircularThumb.END
                            }

                            draggingThumb = activeThumb ?: CircularThumb.END
                            down.consume()

                            // If the user tapped directly on the ring away from both thumbs,
                            // snap the closer thumb immediately.
                            if (!isNearThumb && activeThumb != null) {
                                val snappedClock = touchPointToClockHour(down.position, center)
                                val (nextStart, nextEnd) = resolveClockThumbDrag(
                                    activeThumb = activeThumb,
                                    targetClockHour = snappedClock,
                                    nowClockHour = baseClock,
                                    currentStartIndex = liveStart,
                                    currentEndIndex = liveEnd,
                                    maxAvailableIndex = currentMaxIndexState,
                                )
                                if (nextStart != liveStart || nextEnd != liveEnd) {
                                    liveStart = nextStart
                                    liveEnd = nextEnd
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    currentOnSelectRange(nextStart, nextEnd)
                                }
                            }

                            var lastReportedStart = liveStart
                            var lastReportedEnd = liveEnd
                            val pointerId = down.id

                            try {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == pointerId }
                                        ?: event.changes.firstOrNull()
                                        ?: break

                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }

                                    // Ignore movements right at exact center where atan2 is unstable.
                                    if ((change.position - center).getDistance() >= trackRadius * 0.2f) {
                                        val targetClock = touchPointToClockHour(change.position, center)

                                        if (activeThumb == null) {
                                            if (targetClock != initialStartClock) {
                                                val cwDelta = ((targetClock - initialStartClock) % 24 + 24) % 24
                                                activeThumb = if (cwDelta in 1..12) {
                                                    CircularThumb.END
                                                } else {
                                                    CircularThumb.START
                                                }
                                                draggingThumb = activeThumb
                                            }
                                        }

                                        val resolvedThumb = activeThumb
                                        if (resolvedThumb != null) {
                                            val (nextStart, nextEnd) = resolveClockThumbDrag(
                                                activeThumb = resolvedThumb,
                                                targetClockHour = targetClock,
                                                nowClockHour = baseClock,
                                                currentStartIndex = lastReportedStart,
                                                currentEndIndex = lastReportedEnd,
                                                maxAvailableIndex = currentMaxIndexState,
                                            )
                                            if (nextStart != lastReportedStart || nextEnd != lastReportedEnd) {
                                                lastReportedStart = nextStart
                                                lastReportedEnd = nextEnd
                                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                currentOnSelectRange(nextStart, nextEnd)
                                            }
                                        }
                                    }
                                    change.consume()
                                }
                            } finally {
                                draggingThumb = null
                                currentOnFinished()
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val trackRadius = (size.minDimension / 2f - trackInsetPx).coerceAtLeast(1f)
                    val arcTopLeft = Offset(center.x - trackRadius, center.y - trackRadius)
                    val arcSize = Size(trackRadius * 2f, trackRadius * 2f)

                    // 1. Full 24-hour background ring track.
                    drawCircle(
                        color = trackColor,
                        radius = trackRadius,
                        center = center,
                        style = Stroke(width = trackStrokePx),
                    )

                    // 2. Highlighted active arc sweeping clockwise from startHour to endHour
                    //    (wraps seamlessly across 00/24 at top).
                    when {
                        durationHours >= 24 -> {
                            drawCircle(
                                color = activeArcColor,
                                radius = trackRadius,
                                center = center,
                                style = Stroke(width = trackStrokePx),
                            )
                        }

                        durationHours > 0 -> {
                            drawArc(
                                color = activeArcColor,
                                startAngle = startAngleDeg,
                                sweepAngle = durationHours * 15f,
                                useCenter = false,
                                topLeft = arcTopLeft,
                                size = arcSize,
                                style = Stroke(width = trackStrokePx, cap = StrokeCap.Round),
                            )
                        }
                    }

                    // 3. Subtle 24-hour tick marks just inside the ring track.
                    val tickOuterRadius = trackRadius - trackStrokePx / 2f - (if (isCompactDial) 2.dp else 2.5.dp).toPx()
                    val minorTickInnerRadius = tickOuterRadius - (if (isCompactDial) 2.dp else 2.5.dp).toPx()
                    val majorTickInnerRadius = tickOuterRadius - (if (isCompactDial) 3.5.dp else 4.5.dp).toPx()
                    for (hour in 0 until 24) {
                        val isCardinal = hour % 6 == 0
                        val angle = clockHourToAngleDegrees(hour)
                        val innerR = if (isCardinal) majorTickInnerRadius else minorTickInnerRadius
                        drawLine(
                            color = if (isCardinal) majorTickColor else tickColor,
                            start = polarToOffset(center, innerR, angle),
                            end = polarToOffset(center, tickOuterRadius, angle),
                            strokeWidth = if (isCardinal) 1.4.dp.toPx() else 0.9.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }

                    // 4. Subtle cardinal hour labels: 00 (top), 06 (right), 12 (bottom), 18 (left).
                    val labelRadius = majorTickInnerRadius - (if (isCompactDial) 7.5.dp else 9.5.dp).toPx()
                    val cardinals = listOf(
                        0 to "00",
                        6 to "06",
                        12 to "12",
                        18 to "18",
                    )
                    for ((hour, label) in cardinals) {
                        val measured = textMeasurer.measure(text = label, style = cardinalLabelStyle)
                        val anchor = polarToOffset(center, labelRadius, clockHourToAngleDegrees(hour))
                        drawText(
                            textLayoutResult = measured,
                            topLeft = Offset(
                                x = anchor.x - measured.size.width / 2f,
                                y = anchor.y - measured.size.height / 2f,
                            ),
                        )
                    }

                    // 5. Subtle current-hour orientation dot just outside the track ring.
                    val nowDotCenter = polarToOffset(
                        center = center,
                        radius = trackRadius + trackStrokePx / 2f + 4.dp.toPx(),
                        angleDegrees = nowAngleDeg,
                    )
                    drawCircle(
                        color = nowDotColor,
                        radius = 2.dp.toPx(),
                        center = nowDotCenter,
                    )

                    // 6. Start & end draggable thumbs along the ring track.
                    val startThumbCenter = polarToOffset(center, trackRadius, startAngleDeg)
                    val endThumbCenter = polarToOffset(center, trackRadius, endAngleDeg)

                    // Start thumb (outlined Material You ring so start vs end is unmistakable).
                    val startActive = draggingThumb == CircularThumb.START
                    if (startActive) {
                        drawCircle(
                            color = activeArcColor.copy(alpha = 0.22f),
                            radius = thumbHaloRadiusPx,
                            center = startThumbCenter,
                        )
                    }
                    val startRadius = if (startActive) thumbRadiusPx * 1.12f else thumbRadiusPx
                    drawCircle(
                        color = thumbSurfaceColor,
                        radius = startRadius,
                        center = startThumbCenter,
                    )
                    drawCircle(
                        color = activeArcColor,
                        radius = startRadius,
                        center = startThumbCenter,
                        style = Stroke(width = 2.5.dp.toPx()),
                    )
                    drawCircle(
                        color = activeArcColor,
                        radius = 2.6.dp.toPx(),
                        center = startThumbCenter,
                    )

                    // End thumb (solid primary dot with crisp surface ring border).
                    val endActive = draggingThumb == CircularThumb.END
                    if (endActive) {
                        drawCircle(
                            color = activeArcColor.copy(alpha = 0.22f),
                            radius = thumbHaloRadiusPx,
                            center = endThumbCenter,
                        )
                    }
                    val endRadius = if (endActive) thumbRadiusPx * 1.12f else thumbRadiusPx
                    drawCircle(
                        color = activeArcColor,
                        radius = endRadius,
                        center = endThumbCenter,
                    )
                    drawCircle(
                        color = thumbSurfaceColor,
                        radius = endRadius,
                        center = endThumbCenter,
                        style = Stroke(width = 1.8.dp.toPx()),
                    )
                    drawCircle(
                        color = onPrimaryColor,
                        radius = 2.6.dp.toPx(),
                        center = endThumbCenter,
                    )
                }

                // 7. Center readout: clean 24-hour range & duration ONLY (no +Xh prefixes or AM/PM).
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.padding(horizontal = if (isCompactDial) 12.dp else 14.dp),
                ) {
                    Text(
                        text = rangeText,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontSize = when {
                                diameter < 146.dp -> 10.5.sp
                                isCompactDial -> 11.sp
                                diameter < 168.dp -> 11.5.sp
                                diameter < 176.dp -> 12.5.sp
                                else -> 13.sp
                            },
                            lineHeight = if (isCompactDial) 14.sp else 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                        ),
                        color = colorScheme.onSurface,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = durationText,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = when {
                                isCompactDial -> 10.5.sp
                                diameter < 176.dp -> 11.5.sp
                                else -> 12.sp
                            },
                            lineHeight = if (isCompactDial) 13.sp else 15.sp,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum",
                        ),
                        color = colorScheme.primary,
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}
