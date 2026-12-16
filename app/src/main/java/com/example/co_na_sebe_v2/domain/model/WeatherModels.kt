package com.example.co_na_sebe_v2.domain.model

import kotlinx.serialization.Serializable

enum class OutfitTier(
    val glbNodeName: String,
    val displayLabel: String,
) {
    SUMMER(glbNodeName = "Outfit_Summer", displayLabel = "Light summer wear"),
    MILD(glbNodeName = "Outfit_Mild", displayLabel = "Sweater or light layer"),
    COOL(glbNodeName = "Outfit_Cool", displayLabel = "Jacket & warm layers"),
    WINTER(glbNodeName = "Outfit_Winter", displayLabel = "Winter coat & beanie"),
}

data class CharacterAppearance(
    val outfit: OutfitTier,
    val hasUmbrella: Boolean,
)

@Serializable
data class HourlyWeatherPoint(
    val isoTime: String,
    val hourLabel: String,
    val apparentTemperatureC: Double,
    val temperature2mC: Double,
    val precipitationProbability: Int,
    val precipitationMm: Double,
    val weatherCode: Int,
)

data class EvaluatedHourWeather(
    val hourIndex: Int, // 0..23 (represents 1..24h rolling window)
    val isoTime: String,
    val hourLabel: String,
    val apparentTemperatureC: Double,
    val temperature2mC: Double,
    val precipitationProbability: Int,
    val precipitationMm: Double,
    val weatherCode: Int,
    val appearance: CharacterAppearance,
    val isDualCity: Boolean = false,
    val colderCityName: String? = null,
    val wetterCityName: String? = null,
    val windowMinApparentTemperatureC: Double = apparentTemperatureC,
    val windowMinTempHourIndex: Int = hourIndex,
    val windowMinTempHourLabel: String = hourLabel,
    val windowMinTempCityName: String? = colderCityName,
    val windowMaxPrecipitationProbability: Int = precipitationProbability,
    val windowMaxPrecipitationMm: Double = precipitationMm,
    val windowWorstWeatherCode: Int = weatherCode,
)

data class WeatherForecastResult(
    val title: String,
    val subtitle: String?,
    val isDualCity: Boolean,
    val isAutoWeekdayActive: Boolean,
    val activeCombinationId: String?,
    val hours: List<EvaluatedHourWeather>,
    val fetchedAtMillis: Long,
    val selectedHorizonHours: Int = 0,
)
