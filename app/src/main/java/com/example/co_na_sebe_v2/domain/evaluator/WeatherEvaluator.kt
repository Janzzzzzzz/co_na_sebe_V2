package com.example.co_na_sebe_v2.domain.evaluator

import com.example.co_na_sebe_v2.domain.model.CharacterAppearance
import com.example.co_na_sebe_v2.domain.model.EvaluatedHourWeather
import com.example.co_na_sebe_v2.domain.model.EvaluatedRangeWeather
import com.example.co_na_sebe_v2.domain.model.HourlyWeatherPoint
import com.example.co_na_sebe_v2.domain.model.WeatherLocation
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Evaluates 0..24h (25-slot) forecasts for a single location or worst-case dual-city combination.
 *
 * When two locations are combined for a given hour, the evaluator selects:
 * - Lower apparent temperature (colder leg)
 * - Higher precipitation probability and precipitation volume (wetter leg)
 * - Harsher WMO weather code (using [OutfitMapper.weatherSeverityScore] so valid codes always
 *   beat missing/unknown codes)
 *
 * For any selected time window `[startHour, endHour]` (`0 <= startHour <= endHour <= 24`),
 * [evaluateRange] evaluates hourly slots strictly inside `startHour..endHour` inclusive:
 * - Minimum apparent temperature across `startHour..endHour` (and both cities if dual) for base
 *   [com.example.co_na_sebe_v2.domain.model.ThermalState] and outfit tier
 * - Maximum precipitation probability, precipitation volume, and harshest WMO code across
 *   `startHour..endHour` for WMO shell/footwear/accessory overlays and umbrella visibility
 */
object WeatherEvaluator {

    const val MAX_HORIZON_HOUR = 24
    const val FORECAST_HOURS = MAX_HORIZON_HOUR + 1 // 25 slots: 0 (Now) through 24 (+24h)
    const val EXTENDED_FORECAST_HOURS = 48 // 48 rolling hours so tomorrow's commute & 24h dial wraparound always resolve
    const val MAX_MANUAL_SLOT_INDEX = EXTENDED_FORECAST_HOURS - 1
    const val DEFAULT_WIDGET_HORIZON_INDEX = 0

    fun evaluateSingle(
        points: List<HourlyWeatherPoint>,
        maxHours: Int = EXTENDED_FORECAST_HOURS,
    ): List<EvaluatedHourWeather> {
        val snapshots = points.take(maxHours.coerceAtLeast(1)).mapIndexed { index, point ->
            val recommendation = OutfitMapper.evaluateRecommendation(
                apparentTemperatureC = point.apparentTemperatureC,
                precipitationProbability = point.precipitationProbability,
                precipitationMm = point.precipitationMm,
                weatherCode = point.weatherCode,
            )
            EvaluatedHourWeather(
                hourIndex = index,
                isoTime = point.isoTime,
                hourLabel = point.hourLabel,
                apparentTemperatureC = point.apparentTemperatureC,
                temperature2mC = point.temperature2mC,
                precipitationProbability = point.precipitationProbability,
                precipitationMm = point.precipitationMm,
                weatherCode = point.weatherCode,
                appearance = recommendation.appearance,
                recommendation = recommendation,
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
        maxHours: Int = EXTENDED_FORECAST_HOURS,
    ): List<EvaluatedHourWeather> {
        val count = minOf(maxHours.coerceAtLeast(1), primaryPoints.size, secondaryPoints.size)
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
            val hasLiquidRain = (a.weatherCode != null && a.weatherCode in OutfitMapper.RAIN_WMO_CODES) ||
                (b.weatherCode != null && b.weatherCode in OutfitMapper.RAIN_WMO_CODES)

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

            val recommendation = OutfitMapper.evaluateRecommendation(
                apparentTemperatureC = worstApparent,
                precipitationProbability = worstProb,
                precipitationMm = worstPrecip,
                weatherCode = worstCode,
                hasLiquidRainInWindow = hasLiquidRain,
            )

            EvaluatedHourWeather(
                hourIndex = index,
                isoTime = a.isoTime,
                hourLabel = a.hourLabel,
                apparentTemperatureC = worstApparent,
                temperature2mC = worstTemp,
                precipitationProbability = worstProb,
                precipitationMm = worstPrecip,
                weatherCode = worstCode,
                appearance = recommendation.appearance,
                recommendation = recommendation,
                isDualCity = true,
                colderCityName = colderCity,
                wetterCityName = wetterCity,
            )
        }
        return applyCumulativeWindow(snapshots)
    }

    /**
     * Evaluates hourly forecast slots strictly within the inclusive range
     * `startHour..endHour` (ignoring all weather before `startHour` or after `endHour`).
     *
     * Used identically by both the main app screen and the home screen widget to determine
     * the target layered recommendation, outfit (minimum apparent temperature in range), and
     * umbrella visibility (maximum precipitation / worst rain code in range).
     */
    fun evaluateRange(
        hours: List<EvaluatedHourWeather>,
        startHour: Int,
        endHour: Int,
    ): EvaluatedRangeWeather? {
        if (hours.isEmpty()) return null
        val maxIndex = hours.lastIndex
        val clampedStart = startHour.coerceIn(0, maxIndex)
        val clampedEnd = endHour.coerceIn(clampedStart, maxIndex)

        val first = hours[clampedStart]
        val last = hours[clampedEnd]

        var minApparent = Double.POSITIVE_INFINITY
        var maxApparent = Double.NEGATIVE_INFINITY
        var minTempHourIndex = clampedStart
        var minTempHourLabel = first.hourLabel
        var minTempCityName: String? = first.colderCityName

        var maxProb = Int.MIN_VALUE
        var maxPrecipMm = 0.0
        var maxRainHourIndex = clampedStart
        var maxRainHourLabel = first.hourLabel
        var maxRainCityName: String? = first.wetterCityName

        var worstCode: Int? = first.weatherCode
        var worstSeverity = Int.MIN_VALUE
        var anyLiquidRainInRange = false

        for (index in clampedStart..clampedEnd) {
            val hour = hours[index]
            if (hour.apparentTemperatureC < minApparent) {
                minApparent = hour.apparentTemperatureC
                minTempHourIndex = index
                minTempHourLabel = hour.hourLabel
                minTempCityName = hour.colderCityName
            }
            if (hour.apparentTemperatureC > maxApparent) {
                maxApparent = hour.apparentTemperatureC
            }
            val isWetterHour = hour.precipitationProbability > maxProb ||
                (hour.precipitationProbability == maxProb && hour.precipitationMm > maxPrecipMm)
            if (isWetterHour) {
                maxRainHourIndex = index
                maxRainHourLabel = hour.hourLabel
                maxRainCityName = hour.wetterCityName
            } else if (maxRainCityName == null &&
                hour.wetterCityName != null &&
                hour.precipitationProbability == maxProb
            ) {
                maxRainCityName = hour.wetterCityName
            }
            if (hour.precipitationProbability > maxProb) {
                maxProb = hour.precipitationProbability
            }
            if (hour.precipitationMm > maxPrecipMm) {
                maxPrecipMm = hour.precipitationMm
            }
            val severity = OutfitMapper.weatherSeverityScore(hour.weatherCode)
            if (severity > worstSeverity) {
                worstSeverity = severity
                worstCode = hour.weatherCode
            }
            if (hour.weatherCode != null && hour.weatherCode in OutfitMapper.RAIN_WMO_CODES) {
                anyLiquidRainInRange = true
            }
        }

        val recommendation = OutfitMapper.evaluateRecommendation(
            apparentTemperatureC = minApparent,
            precipitationProbability = maxProb,
            precipitationMm = maxPrecipMm,
            weatherCode = worstCode,
            hasLiquidRainInWindow = anyLiquidRainInRange,
        )

        return EvaluatedRangeWeather(
            startHourIndex = clampedStart,
            endHourIndex = clampedEnd,
            startHour = first,
            endHour = last,
            isDualCity = first.isDualCity,
            minApparentTemperatureC = minApparent,
            maxApparentTemperatureC = maxApparent,
            minTempHourIndex = minTempHourIndex,
            minTempHourLabel = minTempHourLabel,
            minTempCityName = minTempCityName,
            maxPrecipitationProbability = maxProb,
            maxPrecipitationMm = maxPrecipMm,
            maxRainHourIndex = maxRainHourIndex,
            maxRainHourLabel = maxRainHourLabel,
            maxRainCityName = maxRainCityName,
            worstWeatherCode = worstCode,
            appearance = recommendation.appearance,
            recommendation = recommendation,
        )
    }

    /**
     * Returns the worst-case character appearance strictly for the inclusive range
     * `startHour..endHour`, shared identically by the main app screen and the home screen widget.
     */
    fun appearanceForRange(
        hours: List<EvaluatedHourWeather>,
        startHour: Int,
        endHour: Int,
    ): CharacterAppearance? = evaluateRange(hours, startHour, endHour)?.appearance

    /**
     * Returns the cumulative worst-case appearance for the inclusive time window
     * `0..selectedHorizonHours`.
     */
    fun appearanceForHorizon(
        hours: List<EvaluatedHourWeather>,
        selectedHorizonHours: Int,
    ): CharacterAppearance? = appearanceForRange(hours, 0, selectedHorizonHours)

    /**
     * Returns the character appearance for the default/current horizon (`0..0`).
     */
    fun defaultWindowAppearance(
        hours: List<EvaluatedHourWeather>,
    ): CharacterAppearance? = appearanceForRange(hours, 0, DEFAULT_WIDGET_HORIZON_INDEX)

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
        var runningWorstCode: Int? = hourlySnapshots.first().weatherCode
        var runningWorstSeverity = Int.MIN_VALUE
        var runningAnyLiquidRain = false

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
            if (hour.weatherCode != null && hour.weatherCode in OutfitMapper.RAIN_WMO_CODES) {
                runningAnyLiquidRain = true
            }

            val windowRecommendation = OutfitMapper.evaluateRecommendation(
                apparentTemperatureC = runningMinApparent,
                precipitationProbability = runningMaxProb,
                precipitationMm = runningMaxPrecipMm,
                weatherCode = runningWorstCode,
                hasLiquidRainInWindow = runningAnyLiquidRain,
            )

            hour.copy(
                appearance = windowRecommendation.appearance,
                recommendation = windowRecommendation,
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
