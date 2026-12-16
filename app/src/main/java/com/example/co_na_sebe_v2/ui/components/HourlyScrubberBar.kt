package com.example.co_na_sebe_v2.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.co_na_sebe_v2.domain.model.EvaluatedHourWeather
import kotlin.math.roundToInt

/**
 * Minimalist bottom 1–24 hour forecast scrubber.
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
