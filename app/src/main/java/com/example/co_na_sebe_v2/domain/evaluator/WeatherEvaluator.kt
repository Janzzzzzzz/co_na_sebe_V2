package com.example.co_na_sebe_v2.domain.evaluator

import com.example.co_na_sebe_v2.domain.model.CharacterAppearance
import com.example.co_na_sebe_v2.domain.model.EvaluatedHourWeather
import com.example.co_na_sebe_v2.domain.model.HourlyWeatherPoint
import com.example.co_na_sebe_v2.domain.model.WeatherLocation
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Evaluates 24-hour forecasts for a single location or worst-case dual-city combination.
 *
 * When two locations are combined for a given hour, the evaluator selects:
 * - Lower apparent temperature (colder leg)
 * - Higher precipitation probability and precipitation volume (wetter leg)
 * - Harsher WMO weather code
 *
 * Additionally, outfit and umbrella selection for each target hour `H` (`0..23`) evaluates the
 * cumulative worst-case across the entire time window `0..H` (from NOW through hour `H`), using:
 * - Minimum apparent temperature across `0..H` (and both cities if dual) for outfit tier
 * - Maximum precipitation probability, precipitation amount, and harshest WMO code across `0..H`
 *   for umbrella visibility
 */
object WeatherEvaluator {

    const val FORECAST_HOURS = 24
    const val DEFAULT_WIDGET_HORIZON_INDEX = 0

    fun evaluateSingle(
        points: List<HourlyWeatherPoint>,
    ): List<EvaluatedHourWeather> {
        val snapshots = points.take(FORECAST_HOURS).mapIndexed { index, point ->
            EvaluatedHourWeather(
                hourIndex = index,
                isoTime = point.isoTime,
                hourLabel = point.hourLabel,
                apparentTemperatureC = point.apparentTemperatureC,
                temperature2mC = point.temperature2mC,
                precipitationProbability = point.precipitationProbability,
                precipitationMm = point.precipitationMm,
                weatherCode = point.weatherCode,
                appearance = OutfitMapper.mapAppearance(
                    apparentTemperatureC = point.apparentTemperatureC,
                    precipitationProbability = point.precipitationProbability,
                    precipitationMm = point.precipitationMm,
                    weatherCode = point.weatherCode,
                ),
                isDualCity = false,
            )
        }
        return applyCumulativeWindow(snapshots)
    }

    fun evaluateDual(
        primary: WeatherLocation,
        primaryPoints: List<HourlyWeatherPoint>,
        secondary: WeatherLocation,
        secondaryPoints: List<HourlyWeatherPoint>,
    ): List<EvaluatedHourWeather> {
        val count = minOf(FORECAST_HOURS, primaryPoints.size, secondaryPoints.size)
        val snapshots = (0 until count).map { index ->
            val a = primaryPoints[index]
            val b = secondaryPoints[index]

            val worstApparent = min(a.apparentTemperatureC, b.apparentTemperatureC)
            val worstTemp = min(a.temperature2mC, b.temperature2mC)
            val worstProb = max(a.precipitationProbability, b.precipitationProbability)
            val worstPrecip = max(a.precipitationMm, b.precipitationMm)
            val worstCode = if (OutfitMapper.weatherSeverityScore(a.weatherCode) >= OutfitMapper.weatherSeverityScore(b.weatherCode)) {
                a.weatherCode
            } else {
                b.weatherCode
            }

            val colderCity = when {
                abs(a.apparentTemperatureC - b.apparentTemperatureC) < 0.4 -> null
                a.apparentTemperatureC < b.apparentTemperatureC -> primary.name
                else -> secondary.name
            }

            val wetterCity = when {
                (worstProb < 20) && (worstPrecip < 0.1) -> null
                a.precipitationProbability > b.precipitationProbability -> primary.name
                b.precipitationProbability > a.precipitationProbability -> secondary.name
                a.precipitationMm > b.precipitationMm + 0.05 -> primary.name
                b.precipitationMm > a.precipitationMm + 0.05 -> secondary.name
                else -> null
            }

            EvaluatedHourWeather(
                hourIndex = index,
                isoTime = a.isoTime,
                hourLabel = a.hourLabel,
                apparentTemperatureC = worstApparent,
                temperature2mC = worstTemp,
                precipitationProbability = worstProb,
                precipitationMm = worstPrecip,
                weatherCode = worstCode,
                appearance = OutfitMapper.mapAppearance(
                    apparentTemperatureC = worstApparent,
                    precipitationProbability = worstProb,
                    precipitationMm = worstPrecip,
                    weatherCode = worstCode,
                ),
                isDualCity = true,
                colderCityName = colderCity,
                wetterCityName = wetterCity,
            )
        }
        return applyCumulativeWindow(snapshots)
    }

    /**
     * Returns the cumulative worst-case appearance for the inclusive time window
     * `0..selectedHorizonHours`, shared identically by the main app screen and the home screen
     * widget.
     */
    fun appearanceForHorizon(
        hours: List<EvaluatedHourWeather>,
        selectedHorizonHours: Int,
    ): CharacterAppearance? {
        if (hours.isEmpty()) return null
        val clampedIndex = selectedHorizonHours.coerceIn(0, hours.lastIndex)
        return hours[clampedIndex].appearance
    }

    /**
     * Returns the character appearance for the default/current horizon (`0..0`).
     */
    fun defaultWindowAppearance(
        hours: List<EvaluatedHourWeather>,
    ): CharacterAppearance? = appearanceForHorizon(hours, DEFAULT_WIDGET_HORIZON_INDEX)

    /**
     * Computes cumulative worst-case appearance (`0..H` inclusive) for every hour `H`,
     * while preserving each hour's individual weather snapshot fields for clear UI readout.
     */
    fun applyCumulativeWindow(
        hourlySnapshots: List<EvaluatedHourWeather>,
    ): List<EvaluatedHourWeather> {
        if (hourlySnapshots.isEmpty()) return emptyList()

        var runningMinApparent = Double.POSITIVE_INFINITY
        var runningMinHourIndex = 0
        var runningMinHourLabel = hourlySnapshots.first().hourLabel
        var runningMinCityName: String? = hourlySnapshots.first().colderCityName
        var runningMaxProb = Int.MIN_VALUE
        var runningMaxPrecipMm = 0.0
        var runningWorstCode = hourlySnapshots.first().weatherCode
        var runningWorstSeverity = Int.MIN_VALUE

        return hourlySnapshots.mapIndexed { index, hour ->
            if (hour.apparentTemperatureC < runningMinApparent) {
                runningMinApparent = hour.apparentTemperatureC
                runningMinHourIndex = index
                runningMinHourLabel = hour.hourLabel
                runningMinCityName = hour.colderCityName
            }
            if (hour.precipitationProbability > runningMaxProb) {
                runningMaxProb = hour.precipitationProbability
            }
            if (hour.precipitationMm > runningMaxPrecipMm) {
                runningMaxPrecipMm = hour.precipitationMm
            }
            val severity = OutfitMapper.weatherSeverityScore(hour.weatherCode)
            if (severity > runningWorstSeverity) {
                runningWorstSeverity = severity
                runningWorstCode = hour.weatherCode
            }

            val windowAppearance = OutfitMapper.mapAppearance(
                apparentTemperatureC = runningMinApparent,
                precipitationProbability = runningMaxProb,
                precipitationMm = runningMaxPrecipMm,
                weatherCode = runningWorstCode,
            )

            hour.copy(
                appearance = windowAppearance,
                windowMinApparentTemperatureC = runningMinApparent,
                windowMinTempHourIndex = runningMinHourIndex,
                windowMinTempHourLabel = runningMinHourLabel,
                windowMinTempCityName = runningMinCityName,
                windowMaxPrecipitationProbability = runningMaxProb,
                windowMaxPrecipitationMm = runningMaxPrecipMm,
                windowWorstWeatherCode = runningWorstCode,
            )
        }
    }
}
