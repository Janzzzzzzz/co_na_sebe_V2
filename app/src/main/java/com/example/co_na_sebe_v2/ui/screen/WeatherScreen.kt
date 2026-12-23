package com.example.co_na_sebe_v2.ui.screen

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Umbrella
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.co_na_sebe_v2.domain.evaluator.OutfitMapper
import com.example.co_na_sebe_v2.domain.evaluator.WeatherEvaluator
import com.example.co_na_sebe_v2.domain.model.CharacterAppearance
import com.example.co_na_sebe_v2.domain.model.CityCombination
import com.example.co_na_sebe_v2.domain.model.DisplayMode
import com.example.co_na_sebe_v2.domain.model.EvaluatedHourWeather
import com.example.co_na_sebe_v2.domain.model.EvaluatedRangeWeather
import com.example.co_na_sebe_v2.domain.model.OutfitTier
import com.example.co_na_sebe_v2.domain.model.WeatherForecastResult
import com.example.co_na_sebe_v2.domain.model.WeatherLocation
import com.example.co_na_sebe_v2.ui.components.Character3DStage
import com.example.co_na_sebe_v2.ui.components.CharacterVerticalPlacement
import com.example.co_na_sebe_v2.ui.components.Circular24HourRangeSlider
import com.example.co_na_sebe_v2.ui.components.HourlyScrubberBar
import com.example.co_na_sebe_v2.ui.components.LocationPickerSheet
import com.example.co_na_sebe_v2.ui.components.VerticalHourlyScrubberBar
import com.example.co_na_sebe_v2.ui.components.formatRangeHeaderLabel
import com.example.co_na_sebe_v2.ui.state.WeatherUiState
import com.example.co_na_sebe_v2.ui.theme.Co_na_sebe_V2Theme
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun WeatherScreen(
    uiState: WeatherUiState,
    onSelectHourRange: (Int, Int) -> Unit,
    onRangeSelectionFinished: () -> Unit,
    onRefresh: () -> Unit,
    onSelectDisplayMode: (DisplayMode) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onSelectSingleLocation: (WeatherLocation) -> Unit,
    onSelectCombination: (CityCombination) -> Unit,
    onToggleAutoWeekday: (Boolean) -> Unit,
    onSaveCombination: (CityCombination, Boolean) -> Unit,
    onDeleteCombination: (String) -> Unit,
    onSearchLocationsOnce: suspend (String) -> List<WeatherLocation>,
    modifier: Modifier = Modifier,
    onResetToCommuteWindow: () -> Unit = {},
    onToggleAutoMode: (Boolean) -> Unit = {},
    onRequestLocationPermission: () -> Unit = {},
) {
    var showLocationSheet by remember { mutableStateOf(false) }

    val configuration = LocalConfiguration.current

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            maxWidth > maxHeight

        if (isLandscape) {
            LandscapeWeatherContent(
                uiState = uiState,
                onSelectHourRange = onSelectHourRange,
                onRangeSelectionFinished = onRangeSelectionFinished,
                onResetToCommuteWindow = onResetToCommuteWindow,
                onRequestLocationPermission = onRequestLocationPermission,
                onOpenLocationPicker = { showLocationSheet = true },
                onRefresh = onRefresh,
            )
        } else {
            PortraitWeatherContent(
                uiState = uiState,
                onSelectHourRange = onSelectHourRange,
                onRangeSelectionFinished = onRangeSelectionFinished,
                onResetToCommuteWindow = onResetToCommuteWindow,
                onRequestLocationPermission = onRequestLocationPermission,
                onOpenLocationPicker = { showLocationSheet = true },
                onRefresh = onRefresh,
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
            onToggleAutoMode = onToggleAutoMode,
            onToggleAutoWeekday = onToggleAutoWeekday,
            onSelectDisplayMode = onSelectDisplayMode,
            onRefresh = onRefresh,
            onSaveCombination = onSaveCombination,
            onDeleteCombination = onDeleteCombination,
            onSearchLocationsOnce = onSearchLocationsOnce,
        )
    }
}

@Composable
private fun PortraitWeatherContent(
    uiState: WeatherUiState,
    onSelectHourRange: (Int, Int) -> Unit,
    onRangeSelectionFinished: () -> Unit,
    onResetToCommuteWindow: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onOpenLocationPicker: () -> Unit,
    onRefresh: () -> Unit,
) {
    val isMinimal = uiState.displayMode == DisplayMode.MINIMAL
    val verticalPlacement = when {
        uiState.isAutoMode && isMinimal -> CharacterVerticalPlacement.LOWERED_AUTO_MINIMAL
        uiState.isAutoMode || isMinimal -> CharacterVerticalPlacement.LOWERED_COMPACT
        else -> CharacterVerticalPlacement.STANDARD_DETAILED
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Enlarged right-hand 24-hour circular dial sized for comfortable one-handed thumb scrubbing.
        val portraitDialDiameter = when {
            maxWidth < 380.dp || maxHeight < 740.dp -> 164.dp
            maxWidth >= 412.dp && maxHeight >= 840.dp -> 178.dp
            else -> 172.dp
        }
        val portraitDetailedBottomPadding = if (maxHeight < 760.dp) 18.dp else 36.dp
        // 1. Single persistent full-area 3D viewport + gesture overlay shared across Auto,
        // MINIMAL, and DETAILED. Keeping its bounds constant across every mode guarantees
        // locked character scale, smooth vertical framing shifts, and uninterrupted touch rotation.
        Character3DStage(
            targetAppearance = uiState.targetAppearance,
            isLandscape = false,
            verticalPlacement = verticalPlacement,
            modifier = Modifier.fillMaxSize(),
        )

        // 2. Fixed-height centered location pill floating above the character's headroom.
        TopLocationBar(
            title = uiState.forecast?.title ?: "Loading…",
            subtitle = if (isMinimal) null else uiState.forecast?.subtitle,
            isDualCity = uiState.forecast?.isDualCity == true,
            isAutoMode = uiState.isAutoMode,
            minimal = isMinimal,
            onOpenLocationPicker = onOpenLocationPicker,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 4.dp, start = 16.dp, end = 16.dp)
                .height(52.dp),
        )

        // 3. Transient error banner pinned right beneath the top bar (only when non-null).
        if (uiState.errorMessage != null) {
            ErrorBanner(
                message = uiState.errorMessage,
                onRefresh = onRefresh,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 60.dp, start = 20.dp, end = 20.dp),
            )
        }

        // 4. Bottom controls hugging the bottom edge below the character's shoes,
        // leaving the entire 3D character zone completely unobstructed for touch rotation.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (uiState.isAutoMode && uiState.autoLocationNotice != null && uiState.errorMessage == null) {
                AutoLocationFallbackNotice(
                    message = uiState.autoLocationNotice,
                    onClick = onRequestLocationPermission,
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .padding(bottom = if (isMinimal) 12.dp else 6.dp),
                )
            }

            if (uiState.isStaleData && uiState.errorMessage == null) {
                StaleCacheNotice(
                    fetchedAtMillis = uiState.forecast?.fetchedAtMillis ?: 0L,
                    onClick = onRefresh,
                    modifier = Modifier
                        .padding(horizontal = 20.dp)
                        .padding(bottom = if (isMinimal && uiState.isAutoMode) 20.dp else 6.dp),
                )
            }

            when {
                // DETAILED manual mode: compact two-column side-by-side row so weather info and
                // the 24-hour circular dial stay neatly below the 3D character's shoes & shadow.
                !isMinimal && !uiState.isAutoMode -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp)
                            .padding(bottom = portraitDetailedBottomPadding),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        DetailedCompactWeatherReadout(
                            range = uiState.selectedRange,
                            isLoading = uiState.isLoading,
                            modifier = Modifier.weight(1f),
                        )

                        Circular24HourRangeSlider(
                            hours = uiState.forecast?.hours.orEmpty(),
                            selectedStartHour = uiState.effectiveStartHour,
                            selectedEndHour = uiState.effectiveEndHour,
                            onSelectHourRange = onSelectHourRange,
                            onRangeSelectionFinished = onRangeSelectionFinished,
                            diameter = portraitDialDiameter,
                            resolvedCommuteWindow = uiState.resolvedCommuteWindow,
                            isCommuteWindowActive = uiState.isCommuteWindowActive,
                            onResetToCommuteWindow = onResetToCommuteWindow,
                        )
                    }
                }

                // DETAILED Auto mode: slider stays hidden; keep centered weather readout.
                !isMinimal -> {
                    DetailedWeatherReadout(
                        range = uiState.selectedRange,
                        isLoading = uiState.isLoading,
                        modifier = Modifier
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 16.dp),
                    )
                }

                // MINIMAL manual mode: preserve single-thumb linear slider unchanged.
                !uiState.isAutoMode -> {
                    HourlyScrubberBar(
                        hours = uiState.forecast?.hours.orEmpty(),
                        selectedStartHour = uiState.effectiveStartHour,
                        selectedEndHour = uiState.effectiveEndHour,
                        onSelectHourRange = onSelectHourRange,
                        onRangeSelectionFinished = onRangeSelectionFinished,
                        minimal = true,
                        resolvedCommuteWindow = uiState.resolvedCommuteWindow,
                        isCommuteWindowActive = uiState.isCommuteWindowActive,
                        onResetToCommuteWindow = onResetToCommuteWindow,
                        modifier = Modifier
                            .padding(horizontal = 24.dp)
                            .padding(bottom = 32.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun LandscapeWeatherContent(
    uiState: WeatherUiState,
    onSelectHourRange: (Int, Int) -> Unit,
    onRangeSelectionFinished: () -> Unit,
    onResetToCommuteWindow: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onOpenLocationPicker: () -> Unit,
    onRefresh: () -> Unit,
) {
    val isMinimal = uiState.displayMode == DisplayMode.MINIMAL

    Row(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .displayCutoutPadding()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 1. Left Column — Slider hidden completely when Auto mode is active.
        // MINIMAL keeps its vertical linear scrubber; DETAILED shows the compact 24-hour circular dial.
        if (!uiState.isAutoMode) {
            key("landscape-slider") {
                if (isMinimal) {
                    VerticalHourlyScrubberBar(
                        hours = uiState.forecast?.hours.orEmpty(),
                        selectedStartHour = uiState.effectiveStartHour,
                        selectedEndHour = uiState.effectiveEndHour,
                        onSelectHourRange = onSelectHourRange,
                        onRangeSelectionFinished = onRangeSelectionFinished,
                        minimal = true,
                        resolvedCommuteWindow = uiState.resolvedCommuteWindow,
                        isCommuteWindowActive = uiState.isCommuteWindowActive,
                        onResetToCommuteWindow = onResetToCommuteWindow,
                        modifier = Modifier
                            .width(84.dp)
                            .fillMaxHeight(),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .width(168.dp)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Circular24HourRangeSlider(
                            hours = uiState.forecast?.hours.orEmpty(),
                            selectedStartHour = uiState.effectiveStartHour,
                            selectedEndHour = uiState.effectiveEndHour,
                            onSelectHourRange = onSelectHourRange,
                            onRangeSelectionFinished = onRangeSelectionFinished,
                            diameter = 160.dp,
                            resolvedCommuteWindow = uiState.resolvedCommuteWindow,
                            isCommuteWindowActive = uiState.isCommuteWindowActive,
                            onResetToCommuteWindow = onResetToCommuteWindow,
                        )
                    }
                }
            }
        }

        // 2. Right Content Area — Keyed persistent container so hiding/showing the slider or
        // toggling Minimal <-> Detailed never tears down or resets SceneView or touch gestures.
        key("landscape-stage") {
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                val middleColumnWidth = if (isMinimal) 0.dp else maxWidth * 0.42f
                val stageWidth = (maxWidth - middleColumnWidth).coerceAtLeast(1.dp)

                // Persistent full-height 3D viewport: height stays locked to fillMaxHeight()
                // across Auto, MINIMAL, and DETAILED so character scale never shifts.
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .width(stageWidth)
                        .fillMaxHeight(),
                ) {
                    Character3DStage(
                        targetAppearance = uiState.targetAppearance,
                        isLandscape = true,
                        modifier = Modifier.fillMaxSize(),
                    )

                    if (isMinimal && uiState.errorMessage != null) {
                        ErrorBanner(
                            message = uiState.errorMessage,
                            onRefresh = onRefresh,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 52.dp),
                        )
                    } else if (isMinimal && uiState.isStaleData) {
                        StaleCacheNotice(
                            fetchedAtMillis = uiState.forecast?.fetchedAtMillis ?: 0L,
                            onClick = onRefresh,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 6.dp),
                        )
                    } else if (isMinimal && uiState.isAutoMode && uiState.autoLocationNotice != null) {
                        AutoLocationFallbackNotice(
                            message = uiState.autoLocationNotice,
                            onClick = onRequestLocationPermission,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 6.dp),
                        )
                    }
                }

                // Minimal-mode centered location pill floating strictly in the top 48dp strip
                if (isMinimal) {
                    TopLocationBar(
                        title = uiState.forecast?.title ?: "Loading…",
                        subtitle = null,
                        isDualCity = uiState.forecast?.isDualCity == true,
                        isAutoMode = uiState.isAutoMode,
                        minimal = true,
                        onOpenLocationPicker = onOpenLocationPicker,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .fillMaxWidth()
                            .height(48.dp),
                    )
                }

                // Detailed-mode middle column strictly to the left of the 3D stage (zero touch overlap)
                if (!isMinimal) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(middleColumnWidth)
                            .fillMaxHeight()
                            .padding(end = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CompactLandscapeLocationBar(
                            title = uiState.forecast?.title ?: "Loading…",
                            subtitle = uiState.forecast?.subtitle,
                            isDualCity = uiState.forecast?.isDualCity == true,
                            isAutoMode = uiState.isAutoMode,
                            onOpenLocationPicker = onOpenLocationPicker,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            LandscapeWeatherReadout(
                                hours = uiState.forecast?.hours.orEmpty(),
                                range = uiState.selectedRange,
                                isLoading = uiState.isLoading,
                                commuteLabel = when {
                                    uiState.isAutoMode -> "Auto · Now"
                                    uiState.isCommuteWindowActive -> uiState.resolvedCommuteWindow?.displayLabel
                                    else -> null
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )

                            if (uiState.errorMessage != null) {
                                ErrorBanner(
                                    message = uiState.errorMessage,
                                    onRefresh = onRefresh,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 4.dp),
                                )
                            } else if (uiState.isStaleData) {
                                StaleCacheNotice(
                                    fetchedAtMillis = uiState.forecast?.fetchedAtMillis ?: 0L,
                                    onClick = onRefresh,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 4.dp),
                                )
                            } else if (uiState.isAutoMode && uiState.autoLocationNotice != null) {
                                AutoLocationFallbackNotice(
                                    message = uiState.autoLocationNotice,
                                    onClick = onRequestLocationPermission,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 4.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AutoLocationFallbackNotice(
    message: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.LocationOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StaleCacheNotice(
    fetchedAtMillis: Long,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = formatStaleCacheLabel(fetchedAtMillis)
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.CloudOff,
                contentDescription = "Offline cached forecast",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal fun formatStaleCacheLabel(
    fetchedAtMillis: Long,
    nowMillis: Long = System.currentTimeMillis(),
): String {
    if (fetchedAtMillis <= 0L || nowMillis <= fetchedAtMillis) {
        return "Offline · Cached forecast"
    }
    val ageMinutes = ((nowMillis - fetchedAtMillis) / 60_000L).coerceAtLeast(1L)
    return when {
        ageMinutes < 60L -> "Offline · Cached ${ageMinutes}m ago"
        ageMinutes < 24L * 60L -> "Offline · Cached ${ageMinutes / 60L}h ago"
        else -> "Offline · Cached ${ageMinutes / (24L * 60L)}d ago"
    }
}

@Composable
private fun ErrorBanner(
    message: String,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.90f),
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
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

@Composable
private fun TopLocationBar(
    title: String,
    subtitle: String?,
    isDualCity: Boolean,
    isAutoMode: Boolean,
    minimal: Boolean,
    onOpenLocationPicker: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        LocationSelectorPill(
            title = title,
            subtitle = subtitle,
            isDualCity = isDualCity,
            isAutoMode = isAutoMode,
            minimal = minimal,
            onClick = onOpenLocationPicker,
        )
    }
}

@Composable
private fun CompactLandscapeLocationBar(
    title: String,
    subtitle: String?,
    isDualCity: Boolean,
    isAutoMode: Boolean,
    onOpenLocationPicker: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        LocationSelectorPill(
            title = title,
            subtitle = subtitle,
            isDualCity = isDualCity,
            isAutoMode = isAutoMode,
            minimal = false,
            onClick = onOpenLocationPicker,
        )
    }
}

@Composable
private fun LocationSelectorPill(
    title: String,
    subtitle: String?,
    isDualCity: Boolean,
    isAutoMode: Boolean,
    minimal: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = if (minimal) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = if (minimal) 0.dp else 1.dp,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = when {
                    isAutoMode -> Icons.Rounded.MyLocation
                    isDualCity -> Icons.AutoMirrored.Rounded.CompareArrows
                    else -> Icons.Rounded.Place
                },
                contentDescription = if (isAutoMode) "Auto current location" else null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Column(
                modifier = Modifier.weight(1f, fill = false),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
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
                contentDescription = "Open location and display settings",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun DetailedCompactWeatherReadout(
    range: EvaluatedRangeWeather?,
    isLoading: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if ((range == null) && isLoading) {
            Text(
                text = "—°",
                style = MaterialTheme.typography.displayMedium.copy(
                    fontSize = 50.sp,
                    lineHeight = 54.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                maxLines = 1,
            )
        } else if (range != null) {
            Text(
                text = "${range.minApparentTemperatureC.roundToInt()}°",
                style = MaterialTheme.typography.displayMedium.copy(
                    fontSize = 50.sp,
                    lineHeight = 54.sp,
                    fontFeatureSettings = "tnum",
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            val conditionSummary = OutfitMapper.weatherSummary(range.worstWeatherCode)
            Text(
                text = if (conditionSummary != null) {
                    "Feels like · $conditionSummary"
                } else {
                    "Feels like"
                },
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            RainIndicatorPill(
                maxPrecipitationProbability = range.maxPrecipitationProbability,
                hasUmbrella = range.appearance.hasUmbrella,
                large = true,
            )
            val caption = buildReadoutCaption(range)
            if (!caption.isNullOrBlank()) {
                Text(
                    text = caption,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 13.sp,
                        lineHeight = 17.sp,
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DetailedWeatherReadout(
    range: EvaluatedRangeWeather?,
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
            if ((range == null) && isLoading) {
                Text(
                    text = "—°",
                    style = MaterialTheme.typography.displayMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                )
            } else if (range != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "${range.minApparentTemperatureC.roundToInt()}°",
                        style = MaterialTheme.typography.displayMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        val conditionSummary = OutfitMapper.weatherSummary(range.worstWeatherCode)
                        Text(
                            text = if (conditionSummary != null) {
                                "Feels like · $conditionSummary"
                            } else {
                                "Feels like"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        RainIndicatorPill(
                            maxPrecipitationProbability = range.maxPrecipitationProbability,
                            hasUmbrella = range.appearance.hasUmbrella,
                        )
                    }
                }
            }
        }

        ReadoutCaptionSlot(range = range)
    }
}

@Composable
private fun LandscapeWeatherReadout(
    hours: List<EvaluatedHourWeather>,
    range: EvaluatedRangeWeather?,
    isLoading: Boolean,
    modifier: Modifier = Modifier,
    commuteLabel: String? = null,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if ((range == null) && isLoading) {
            Text(
                text = "—°",
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
            )
        } else if (range != null) {
            Text(
                text = commuteLabel ?: formatRangeHeaderLabel(hours, range.startHourIndex, range.endHourIndex),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${range.minApparentTemperatureC.roundToInt()}°",
                style = MaterialTheme.typography.displayLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            val conditionSummary = OutfitMapper.weatherSummary(range.worstWeatherCode)
            Text(
                text = if (conditionSummary != null) {
                    "Feels like · $conditionSummary"
                } else {
                    "Feels like"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(10.dp))
            RainIndicatorPill(
                maxPrecipitationProbability = range.maxPrecipitationProbability,
                hasUmbrella = range.appearance.hasUmbrella,
            )
            Spacer(Modifier.height(6.dp))
            ReadoutCaptionSlot(range = range)
        }
    }
}

@Composable
private fun ReadoutCaptionSlot(
    range: EvaluatedRangeWeather?,
) {
    // Fixed-height reserved slot for the single optional subtitle line below the temperature
    // (e.g. "Low at 07:00" or "Low at 22:00 · Colder in Kolín") so appearing, disappearing, or
    // updating text NEVER re-layouts or resizes the 3D stage.
    val readoutCaption = range?.let { buildReadoutCaption(it) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = readoutCaption.orEmpty(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun RainIndicatorPill(
    maxPrecipitationProbability: Int,
    hasUmbrella: Boolean,
    large: Boolean = false,
) {
    val containerColor = if (hasUmbrella) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val contentColor = if (hasUmbrella) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    val label = when {
        hasUmbrella && maxPrecipitationProbability > 0 -> "$maxPrecipitationProbability% · Umbrella"
        hasUmbrella -> "Rain · Umbrella"
        else -> "$maxPrecipitationProbability% rain"
    }

    Surface(
        shape = CircleShape,
        color = containerColor,
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (large) 12.dp else 10.dp,
                vertical = if (large) 5.dp else 4.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (hasUmbrella) Icons.Rounded.Umbrella else Icons.Rounded.WaterDrop,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(if (large) 16.dp else 14.dp),
            )
            Spacer(Modifier.width(if (large) 6.dp else 5.dp))
            Text(
                text = label,
                style = if (large) {
                    MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                } else {
                    MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium)
                },
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun buildReadoutCaption(range: EvaluatedRangeWeather): String? {
    val parts = mutableListOf<String>()

    if (!range.isSingleHour) {
        parts += "Low at ${range.minTempHourLabel}"
    }

    if (range.isDualCity) {
        range.minTempCityName?.let { parts += "Colder in $it" }
        if (range.isSingleHour || range.appearance.hasUmbrella) {
            range.maxRainCityName?.let { parts += "Wetter in $it" }
        }
    }

    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

private fun previewSampleUiState(
    displayMode: DisplayMode = DisplayMode.DETAILED,
): WeatherUiState {
    val rawHours = List(WeatherEvaluator.EXTENDED_FORECAST_HOURS) { idx ->
        val temp = when (idx) {
            in 0..5 -> 16.0
            in 6..11 -> if (idx == 8) 9.0 else 15.0
            else -> 13.0
        }
        // Rain occurs only before +6h so the +6h -> +11h window stays dry
        val rain = if (idx in 1..4) 75 else 10
        val hh = String.format(Locale.US, "%02d", (14 + idx) % 24)
        EvaluatedHourWeather(
            hourIndex = idx,
            isoTime = "2026-12-16T$hh:00",
            hourLabel = "$hh:00",
            apparentTemperatureC = temp,
            temperature2mC = temp + 1.0,
            precipitationProbability = rain,
            precipitationMm = if (rain >= 45) 1.6 else 0.0,
            weatherCode = if (rain >= 45) 61 else 2,
            appearance = CharacterAppearance(OutfitTier.COOL, hasUmbrella = rain >= 45),
            isDualCity = true,
            colderCityName = "Kolín",
            wetterCityName = if (rain >= 45) "Praha" else null,
        )
    }
    val sampleHours = WeatherEvaluator.applyCumulativeWindow(rawHours)
    return WeatherUiState(
        isLoading = false,
        forecast = WeatherForecastResult(
            title = "Kolín + Praha",
            subtitle = "Auto · Mon–Fri",
            isDualCity = true,
            isAutoWeekdayActive = true,
            activeCombinationId = "default-kolin-praha",
            hours = sampleHours,
            fetchedAtMillis = 0L,
            selectedStartHour = 6,
            selectedEndHour = 11,
        ),
        selectedStartHour = 6,
        selectedEndHour = 11,
        displayMode = displayMode,
    )
}

@Preview(name = "Portrait Detailed Light", showBackground = true)
@Composable
private fun WeatherScreenPreview() {
    Co_na_sebe_V2Theme(darkTheme = false, dynamicColor = false) {
        WeatherScreen(
            uiState = previewSampleUiState(DisplayMode.DETAILED),
            onSelectHourRange = { _, _ -> },
            onRangeSelectionFinished = {},
            onRefresh = {},
            onSelectDisplayMode = {},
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

@Preview(name = "Portrait Minimal Light", showBackground = true)
@Composable
private fun WeatherScreenMinimalPreview() {
    Co_na_sebe_V2Theme(darkTheme = false, dynamicColor = false) {
        WeatherScreen(
            uiState = previewSampleUiState(DisplayMode.MINIMAL),
            onSelectHourRange = { _, _ -> },
            onRangeSelectionFinished = {},
            onRefresh = {},
            onSelectDisplayMode = {},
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

@Preview(
    name = "Portrait Detailed Dark",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun WeatherScreenDarkPreview() {
    Co_na_sebe_V2Theme(darkTheme = true, dynamicColor = false) {
        WeatherScreen(
            uiState = previewSampleUiState(DisplayMode.DETAILED),
            onSelectHourRange = { _, _ -> },
            onRangeSelectionFinished = {},
            onRefresh = {},
            onSelectDisplayMode = {},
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

@Preview(
    name = "Landscape Detailed",
    showBackground = true,
    device = "spec:width=891dp,height=411dp,dpi=420",
)
@Composable
private fun WeatherScreenLandscapePreview() {
    Co_na_sebe_V2Theme(darkTheme = false, dynamicColor = false) {
        WeatherScreen(
            uiState = previewSampleUiState(DisplayMode.DETAILED),
            onSelectHourRange = { _, _ -> },
            onRangeSelectionFinished = {},
            onRefresh = {},
            onSelectDisplayMode = {},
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

@Preview(
    name = "Landscape Minimal",
    showBackground = true,
    device = "spec:width=891dp,height=411dp,dpi=420",
)
@Composable
private fun WeatherScreenMinimalLandscapePreview() {
    Co_na_sebe_V2Theme(darkTheme = false, dynamicColor = false) {
        WeatherScreen(
            uiState = previewSampleUiState(DisplayMode.MINIMAL),
            onSelectHourRange = { _, _ -> },
            onRangeSelectionFinished = {},
            onRefresh = {},
            onSelectDisplayMode = {},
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
