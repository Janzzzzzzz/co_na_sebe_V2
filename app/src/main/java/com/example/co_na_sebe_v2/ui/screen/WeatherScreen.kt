package com.example.co_na_sebe_v2.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.co_na_sebe_v2.domain.evaluator.OutfitMapper
import com.example.co_na_sebe_v2.domain.model.CharacterAppearance
import com.example.co_na_sebe_v2.domain.model.CityCombination
import com.example.co_na_sebe_v2.domain.model.EvaluatedHourWeather
import com.example.co_na_sebe_v2.domain.model.OutfitTier
import com.example.co_na_sebe_v2.domain.model.WeatherForecastResult
import com.example.co_na_sebe_v2.domain.model.WeatherLocation
import com.example.co_na_sebe_v2.ui.components.Character3DStage
import com.example.co_na_sebe_v2.ui.components.HourlyScrubberBar
import com.example.co_na_sebe_v2.ui.components.LocationPickerSheet
import com.example.co_na_sebe_v2.ui.state.WeatherUiState
import com.example.co_na_sebe_v2.ui.theme.Co_na_sebe_V2Theme
import kotlin.math.roundToInt

@Composable
fun WeatherScreen(
    uiState: WeatherUiState,
    onSelectHourIndex: (Int) -> Unit,
    onHourSelectionFinished: () -> Unit,
    onRefresh: () -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectSingleLocation: (WeatherLocation) -> Unit,
    onSelectCombination: (CityCombination) -> Unit,
    onToggleAutoWeekday: (Boolean) -> Unit,
    onSaveCombination: (CityCombination, Boolean) -> Unit,
    onDeleteCombination: (String) -> Unit,
    onSearchLocationsOnce: suspend (String) -> List<WeatherLocation>,
    modifier: Modifier = Modifier,
) {
    var showLocationSheet by remember { mutableStateOf(false) }

    val bgTop = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.24f)
    val bgBottom = MaterialTheme.colorScheme.surface

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(colors = listOf(bgTop, bgBottom, bgBottom))),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(10.dp))

            // Fixed-height top location pill so toggling subtitles never shifts the 3D viewport.
            TopLocationBar(
                title = uiState.forecast?.title ?: "Loading…",
                subtitle = uiState.forecast?.subtitle,
                isDualCity = uiState.forecast?.isDualCity == true,
                isRefreshing = uiState.isRefreshing,
                onOpenLocationPicker = { showLocationSheet = true },
                onRefresh = onRefresh,
                modifier = Modifier.height(56.dp),
            )

            // Central interactive 3D character stage in a layout-stable Box container.
            // Any transient error banner overlays the top of this Box without resizing the stage.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                Character3DStage(
                    targetAppearance = uiState.targetAppearance,
                    modifier = Modifier.fillMaxSize(),
                )

                if (uiState.errorMessage != null) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.90f),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 8.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = uiState.errorMessage,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f, fill = false),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(8.dp))
                            TextButton(onClick = onRefresh) {
                                Text("Retry")
                            }
                        }
                    }
                }
            }

            // Minimal key readout with a fixed-height reserved slot for the optional comparison
            // subtitle ("Colder in ...") so changing hours NEVER resizes the 3D stage above.
            MinimalWeatherReadout(
                hour = uiState.selectedHour,
                isLoading = uiState.isLoading,
                modifier = Modifier.padding(bottom = 12.dp),
            )

            // Bottom 1–24 hour slider isolated from 3D stage touch rotation
            HourlyScrubberBar(
                hours = uiState.forecast?.hours.orEmpty(),
                selectedHourIndex = uiState.selectedHourIndex,
                onSelectHourIndex = onSelectHourIndex,
                onHourSelectionFinished = onHourSelectionFinished,
                modifier = Modifier.padding(bottom = 14.dp),
            )
        }
    }

    if (showLocationSheet) {
        LocationPickerSheet(
            uiState = uiState,
            onDismiss = { showLocationSheet = false },
            onQueryChange = onSearchQueryChange,
            onSelectSingleLocation = onSelectSingleLocation,
            onSelectCombination = onSelectCombination,
            onToggleAutoWeekday = onToggleAutoWeekday,
            onSaveCombination = onSaveCombination,
            onDeleteCombination = onDeleteCombination,
            onSearchLocationsOnce = onSearchLocationsOnce,
        )
    }
}

@Composable
private fun TopLocationBar(
    title: String,
    subtitle: String?,
    isDualCity: Boolean,
    isRefreshing: Boolean,
    onOpenLocationPicker: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            onClick = onOpenLocationPicker,
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
            tonalElevation = 1.dp,
        ) {
            Row(
                modifier = Modifier.padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (isDualCity) Icons.AutoMirrored.Rounded.CompareArrows else Icons.Rounded.Place,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Switch location",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        IconButton(
            onClick = onRefresh,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .size(40.dp),
        ) {
            if (isRefreshing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Refresh forecast",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun MinimalWeatherReadout(
    hour: EvaluatedHourWeather?,
    isLoading: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (hour == null && isLoading) {
                Text(
                    text = "—°",
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                )
            } else if (hour != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "${hour.apparentTemperatureC.roundToInt()}°",
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Feels like · ${OutfitMapper.weatherSummary(hour.weatherCode)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        RainIndicatorPill(
                            precipitationProbability = hour.precipitationProbability,
                            hasUmbrella = hour.appearance.hasUmbrella,
                            needsUmbrellaAtSelectedHour = OutfitMapper.needsUmbrella(
                                precipitationProbability = hour.precipitationProbability,
                                precipitationMm = hour.precipitationMm,
                                weatherCode = hour.weatherCode,
                            ),
                            windowMaxPrecipitationProbability = hour.windowMaxPrecipitationProbability,
                        )
                    }
                }
            }
        }

        // Fixed-height reserved slot for optional window-minimum & dual-city comparison caption
        // (e.g. "Low 10° at 09:00 · Colder in Kolín") so appearing/disappearing text NEVER resizes
        // or interrupts the 3D viewport above.
        val readoutCaption = hour?.let { buildReadoutCaption(it) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(22.dp),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedContent(
                targetState = readoutCaption,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "readoutCaption",
            ) { text ->
                if (text != null) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun RainIndicatorPill(
    precipitationProbability: Int,
    hasUmbrella: Boolean,
    needsUmbrellaAtSelectedHour: Boolean,
    windowMaxPrecipitationProbability: Int,
) {
    val containerColor = if (hasUmbrella) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainer
    }
    val contentColor = if (hasUmbrella) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    val label = when {
        hasUmbrella && needsUmbrellaAtSelectedHour -> "$precipitationProbability% · Umbrella"
        hasUmbrella && windowMaxPrecipitationProbability > precipitationProbability ->
            "$precipitationProbability% · Up to $windowMaxPrecipitationProbability%"
        hasUmbrella -> "$precipitationProbability% · Rain earlier"
        else -> "$precipitationProbability% rain"
    }

    Surface(
        shape = CircleShape,
        color = containerColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (hasUmbrella) Icons.Rounded.Umbrella else Icons.Rounded.WaterDrop,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun buildReadoutCaption(hour: EvaluatedHourWeather): String? {
    val parts = mutableListOf<String>()

    var hasWindowMinLabel = false
    if (hour.hourIndex > 0) {
        val minRounded = hour.windowMinApparentTemperatureC.roundToInt()
        val selectedRounded = hour.apparentTemperatureC.roundToInt()
        val colderInWindow = minRounded < selectedRounded ||
            hour.appearance.outfit != OutfitMapper.mapOutfit(hour.apparentTemperatureC)

        if (colderInWindow) {
            hasWindowMinLabel = true
            val minTempText = if (minRounded < selectedRounded) {
                "${minRounded}°"
            } else {
                String.format(java.util.Locale.US, "%.1f°", hour.windowMinApparentTemperatureC)
            }
            val timeLabel = if (hour.windowMinTempHourIndex == 0) {
                "now"
            } else {
                hour.windowMinTempHourLabel
            }
            val citySuffix = if (hour.isDualCity && hour.windowMinTempCityName != null) {
                "in ${hour.windowMinTempCityName}"
            } else {
                "in window"
            }
            parts += "Min $minTempText $citySuffix ($timeLabel)"
        }
    }

    if (hour.isDualCity) {
        if (!hasWindowMinLabel || hour.windowMinTempCityName == null) {
            hour.colderCityName?.let { parts += "Colder in $it" }
        }
        hour.wetterCityName?.let { parts += "Wetter in $it" }
    }

    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

@Preview(showBackground = true)
@Composable
private fun WeatherScreenPreview() {
    val rawHours = List(24) { idx ->
        val temp = when (idx) {
            0 -> 16.0
            2 -> 10.0
            5 -> 24.0
            else -> 14.0 + (idx % 5)
        }
        val rain = if (idx in 2..3) 70 else 15
        val hh = String.format(java.util.Locale.US, "%02d", (14 + idx) % 24)
        EvaluatedHourWeather(
            hourIndex = idx,
            isoTime = "2026-12-16T$hh:00",
            hourLabel = "$hh:00",
            apparentTemperatureC = temp,
            temperature2mC = temp + 1.0,
            precipitationProbability = rain,
            precipitationMm = if (rain >= 45) 1.2 else 0.0,
            weatherCode = if (rain >= 45) 61 else 2,
            appearance = CharacterAppearance(OutfitTier.COOL, hasUmbrella = rain >= 45),
            isDualCity = true,
            colderCityName = "Kolín",
            wetterCityName = if (rain >= 45) "Praha" else null,
        )
    }
    val sampleHours = com.example.co_na_sebe_v2.domain.evaluator.WeatherEvaluator
        .applyCumulativeWindow(rawHours)
    Co_na_sebe_V2Theme {
        WeatherScreen(
            uiState = WeatherUiState(
                isLoading = false,
                forecast = WeatherForecastResult(
                    title = "Kolín + Praha",
                    subtitle = "Auto · Mon–Fri",
                    isDualCity = true,
                    isAutoWeekdayActive = true,
                    activeCombinationId = "default-kolin-praha",
                    hours = sampleHours,
                    fetchedAtMillis = 0L,
                ),
                selectedHourIndex = 5,
            ),
            onSelectHourIndex = {},
            onHourSelectionFinished = {},
            onRefresh = {},
            onSearchQueryChange = {},
            onSelectSingleLocation = {},
            onSelectCombination = {},
            onToggleAutoWeekday = {},
            onSaveCombination = { _, _ -> },
            onDeleteCombination = {},
            onSearchLocationsOnce = { emptyList() },
        )
    }
}
