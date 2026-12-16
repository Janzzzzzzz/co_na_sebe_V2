package com.example.co_na_sebe_v2.domain.evaluator

import androidx.annotation.DrawableRes
import com.example.co_na_sebe_v2.R
import com.example.co_na_sebe_v2.domain.model.CharacterAppearance
import com.example.co_na_sebe_v2.domain.model.OutfitTier

object OutfitMapper {

    const val BASE_CHARACTER_NODE = "BaseCharacter_Jan"
    const val UMBRELLA_NODE = "Prop_Umbrella"
    val ALL_OUTFIT_NODES: Set<String> = OutfitTier.entries.map { it.glbNodeName }.toSet()

    // Apparent temperature thresholds (°C)
    const val SUMMER_MIN_TEMP_C = 21.0
    const val MILD_MIN_TEMP_C = 14.0
    const val COOL_MIN_TEMP_C = 5.0

    // Rain / umbrella thresholds
    const val UMBRELLA_PROBABILITY_THRESHOLD = 45
    const val UMBRELLA_PRECIPITATION_MM_THRESHOLD = 0.3

    private val RAIN_WMO_CODES = setOf(
        51, 53, 55, 56, 57, // Drizzle / freezing drizzle
        61, 63, 65, 66, 67, // Rain / freezing rain
        80, 81, 82,         // Rain showers
        95, 96, 99,         // Thunderstorm
    )

    fun mapAppearance(
        apparentTemperatureC: Double,
        precipitationProbability: Int,
        precipitationMm: Double,
        weatherCode: Int,
    ): CharacterAppearance {
        val outfit = mapOutfit(apparentTemperatureC)
        val hasUmbrella = needsUmbrella(
            precipitationProbability = precipitationProbability,
            precipitationMm = precipitationMm,
            weatherCode = weatherCode,
        )
        return CharacterAppearance(outfit = outfit, hasUmbrella = hasUmbrella)
    }

    fun mapOutfit(apparentTemperatureC: Double): OutfitTier = when {
        apparentTemperatureC >= SUMMER_MIN_TEMP_C -> OutfitTier.SUMMER
        apparentTemperatureC >= MILD_MIN_TEMP_C -> OutfitTier.MILD
        apparentTemperatureC >= COOL_MIN_TEMP_C -> OutfitTier.COOL
        else -> OutfitTier.WINTER
    }

    fun needsUmbrella(
        precipitationProbability: Int,
        precipitationMm: Double,
        weatherCode: Int,
    ): Boolean {
        return precipitationProbability >= UMBRELLA_PROBABILITY_THRESHOLD ||
            precipitationMm >= UMBRELLA_PRECIPITATION_MM_THRESHOLD ||
            weatherCode in RAIN_WMO_CODES
    }

    @DrawableRes
    fun widgetDrawableRes(appearance: CharacterAppearance): Int = when (appearance.outfit) {
        OutfitTier.SUMMER -> if (appearance.hasUmbrella) R.drawable.widget_summer_rain else R.drawable.widget_summer
        OutfitTier.MILD -> if (appearance.hasUmbrella) R.drawable.widget_mild_rain else R.drawable.widget_mild
        OutfitTier.COOL -> if (appearance.hasUmbrella) R.drawable.widget_cool_rain else R.drawable.widget_cool
        OutfitTier.WINTER -> if (appearance.hasUmbrella) R.drawable.widget_winter_rain else R.drawable.widget_winter
    }

    fun weatherSeverityScore(weatherCode: Int): Int = when (weatherCode) {
        95, 96, 99 -> 60 // Thunderstorm
        65, 67, 82 -> 50 // Heavy rain / freezing rain
        61, 63, 66, 80, 81 -> 45 // Rain / showers
        51, 53, 55, 56, 57 -> 40 // Drizzle
        71, 73, 75, 77, 85, 86 -> 35 // Snow
        45, 48 -> 20 // Fog
        3 -> 15 // Overcast
        2 -> 10 // Partly cloudy
        1 -> 5 // Mainly clear
        else -> 0 // Clear sky
    }

    fun weatherSummary(weatherCode: Int): String = when (weatherCode) {
        0 -> "Clear"
        1, 2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Fog"
        51, 53, 55, 56, 57 -> "Drizzle"
        61, 63, 65, 66, 67 -> "Rain"
        71, 73, 75, 77 -> "Snow"
        80, 81, 82 -> "Showers"
        85, 86 -> "Snow showers"
        95, 96, 99 -> "Thunderstorm"
        else -> "Mixed"
    }
}
