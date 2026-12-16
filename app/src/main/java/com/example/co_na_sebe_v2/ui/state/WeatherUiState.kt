package com.example.co_na_sebe_v2.ui.state

import com.example.co_na_sebe_v2.domain.model.CharacterAppearance
import com.example.co_na_sebe_v2.domain.model.CityCombination
import com.example.co_na_sebe_v2.domain.model.EvaluatedHourWeather
import com.example.co_na_sebe_v2.domain.model.OutfitTier
import com.example.co_na_sebe_v2.domain.model.WeatherForecastResult
import com.example.co_na_sebe_v2.domain.model.WeatherLocation

data class WeatherUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val errorMessage: String? = null,
    val forecast: WeatherForecastResult? = null,
    val selectedHourIndex: Int = 0, // 0..23 -> 1..24 hour slider
    val autoWeekdayEnabled: Boolean = true,
    val savedCombinations: List<CityCombination> = emptyList(),
    val recentLocations: List<WeatherLocation> = emptyList(),
    val searchQuery: String = "",
    val searchResults: List<WeatherLocation> = emptyList(),
    val isSearching: Boolean = false,
    val searchError: String? = null,
) {
    val selectedHour: EvaluatedHourWeather?
        get() = forecast?.hours?.getOrNull(selectedHourIndex)
            ?: forecast?.hours?.firstOrNull()

    val targetAppearance: CharacterAppearance
        get() = selectedHour?.appearance ?: CharacterAppearance(
            outfit = OutfitTier.MILD,
            hasUmbrella = false,
        )
}
