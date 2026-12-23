package com.example.co_na_sebe_v2.ui.state

import com.example.co_na_sebe_v2.domain.evaluator.WeatherEvaluator
import com.example.co_na_sebe_v2.domain.model.CharacterAppearance
import com.example.co_na_sebe_v2.domain.model.CityCombination
import com.example.co_na_sebe_v2.domain.model.DisplayMode
import com.example.co_na_sebe_v2.domain.model.EvaluatedRangeWeather
import com.example.co_na_sebe_v2.domain.model.OutfitTier
import com.example.co_na_sebe_v2.domain.model.ResolvedCommuteWindow
import com.example.co_na_sebe_v2.domain.model.WeatherForecastResult
import com.example.co_na_sebe_v2.domain.model.WeatherLocation

data class WeatherUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val forecast: WeatherForecastResult? = null,
    val selectedStartHour: Int = 0, // 0..24 manual slider (or resolved commute start index)
    val selectedEndHour: Int = 0,   // selectedStartHour..24 manual slider (or resolved commute end index)
    val isManualWindowOverride: Boolean = false,
    val isAutoMode: Boolean = false,
    val autoLocationNotice: String? = null,
    val displayMode: DisplayMode = DisplayMode.DETAILED,
    val autoWeekdayEnabled: Boolean = true,
    val savedCombinations: List<CityCombination> = emptyList(),
    val recentLocations: List<WeatherLocation> = emptyList(),
    val searchQuery: String = "",
    val searchResults: List<WeatherLocation> = emptyList(),
    val isSearching: Boolean = false,
    val searchError: String? = null,
) {
    val resolvedCommuteWindow: ResolvedCommuteWindow?
        get() = if (isAutoMode) null else forecast?.resolvedCommuteWindow

    val isCommuteWindowActive: Boolean
        get() = !isAutoMode &&
            resolvedCommuteWindow?.isRecurringCommute == true &&
            !isManualWindowOverride

    val effectiveStartHour: Int
        get() = when {
            isAutoMode -> 0
            isCommuteWindowActive -> resolvedCommuteWindow?.startHourIndex ?: selectedStartHour
            displayMode == DisplayMode.MINIMAL -> 0
            else -> selectedStartHour
        }

    val effectiveEndHour: Int
        get() = when {
            isAutoMode -> 0
            isCommuteWindowActive -> resolvedCommuteWindow?.endHourIndex ?: selectedEndHour
            displayMode == DisplayMode.MINIMAL -> selectedEndHour.coerceIn(0, WeatherEvaluator.MAX_HORIZON_HOUR)
            else -> selectedEndHour
        }

    val selectedRange: EvaluatedRangeWeather?
        get() = forecast?.hours?.let { hours ->
            WeatherEvaluator.evaluateRange(
                hours = hours,
                startHour = effectiveStartHour,
                endHour = effectiveEndHour,
            )
        }

    val isStaleData: Boolean
        get() = forecast?.isStaleData == true

    val targetAppearance: CharacterAppearance
        get() = selectedRange?.appearance ?: CharacterAppearance(
            outfit = OutfitTier.MILD,
            hasUmbrella = false,
        )
}
