package com.example.co_na_sebe_v2.domain.model

import kotlinx.serialization.Serializable

/**
 * Six-tier base thermal state derived strictly from Open-Meteo `apparent_temperature`:
 * - [THERMAL_HOT]: >= 25°C
 * - [THERMAL_WARM]: 18–24°C (`[18.0, 25.0)`)
 * - [THERMAL_MILD]: 12–17°C (`[12.0, 18.0)`)
 * - [THERMAL_COOL]: 5–11°C (`[5.0, 12.0)`)
 * - [THERMAL_COLD]: 0–4°C (`[0.0, 5.0)`)
 * - [THERMAL_FREEZING]: < 0°C
 */
enum class ThermalState(
    val displayLabel: String,
    val baseLayerSummary: String,
) {
    THERMAL_HOT(displayLabel = "Hot", baseLayerSummary = "Breathable light summer wear"),
    THERMAL_WARM(displayLabel = "Warm", baseLayerSummary = "Light tee or airy layer"),
    THERMAL_MILD(displayLabel = "Mild", baseLayerSummary = "Sweater or light layer"),
    THERMAL_COOL(displayLabel = "Cool", baseLayerSummary = "Jacket & warm layers"),
    THERMAL_COLD(displayLabel = "Cold", baseLayerSummary = "Insulated winter coat"),
    THERMAL_FREEZING(displayLabel = "Freezing", baseLayerSummary = "Heavy insulated winter coat & thermal layers"),
}

enum class OuterShellLayer(val displayLabel: String) {
    NONE("No outer shell"),
    LIGHT_LAYER("Light layer"),
    MID_JACKET("Jacket"),
    WATERPROOF_SHELL("Waterproof rain shell"),
    INSULATED_COAT("Insulated winter coat"),
    WATERPROOF_INSULATED_COAT("Waterproof insulated winter coat"),
}

enum class FootwearLayer(val displayLabel: String) {
    BREATHABLE("Breathable shoes"),
    STANDARD("Everyday closed shoes"),
    WATER_RESISTANT("Water-resistant shoes"),
    WATERPROOF_BOOTS("Waterproof boots"),
    INSULATED_WATERPROOF_BOOTS("Insulated waterproof winter boots"),
}

enum class AccessoryItem(val displayLabel: String) {
    SUNGLASSES("Sunglasses"),
    UMBRELLA("Umbrella"),
    BEANIE("Beanie"),
    SCARF("Scarf"),
    GLOVES("Gloves"),
    HIGH_VISIBILITY("High-visibility layer"),
}

enum class WeatherOverlayType {
    NONE,
    CLEAR_SUN,
    CLOUDY,
    FOG,
    DRIZZLE,
    RAIN,
    FREEZING_PRECIPITATION,
    SNOW,
    THUNDERSTORM,
}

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

/**
 * Full layered outfit recommendation produced from Layer 1 ([thermalState] from apparent
 * temperature) plus Layer 2 (WMO [weatherOverlay] shell, footwear, and accessories).
 *
 * [appearance] projects this recommendation into the exact [OutfitTier] + [hasUmbrella] state
 * shared identically by the 3D character (`Outfit_*` + `Prop_Umbrella`) and home screen widget.
 */
data class LayeredOutfitRecommendation(
    val thermalState: ThermalState,
    val weatherOverlay: WeatherOverlayType,
    val outerShell: OuterShellLayer,
    val footwear: FootwearLayer,
    val accessories: Set<AccessoryItem>,
    val outfitTier: OutfitTier,
    val isWmoFallback: Boolean = false,
) {
    val hasUmbrella: Boolean
        get() = AccessoryItem.UMBRELLA in accessories

    val appearance: CharacterAppearance
        get() = CharacterAppearance(
            outfit = outfitTier,
            hasUmbrella = hasUmbrella,
        )
}

@Serializable
data class HourlyWeatherPoint(
    val isoTime: String,
    val hourLabel: String,
    val apparentTemperatureC: Double,
    val temperature2mC: Double,
    val precipitationProbability: Int,
    val precipitationMm: Double,
    val weatherCode: Int? = null,
)

data class EvaluatedHourWeather(
    val hourIndex: Int, // 0..24 (represents Now through +24h rolling window)
    val isoTime: String,
    val hourLabel: String,
    val apparentTemperatureC: Double,
    val temperature2mC: Double,
    val precipitationProbability: Int,
    val precipitationMm: Double,
    val weatherCode: Int?,
    val appearance: CharacterAppearance,
    val recommendation: LayeredOutfitRecommendation? = null,
    val isDualCity: Boolean = false,
    val colderCityName: String? = null,
    val wetterCityName: String? = null,
    val windowMinApparentTemperatureC: Double = apparentTemperatureC,
    val windowMinTempHourIndex: Int = hourIndex,
    val windowMinTempHourLabel: String = hourLabel,
    val windowMinTempCityName: String? = colderCityName,
    val windowMaxPrecipitationProbability: Int = precipitationProbability,
    val windowMaxPrecipitationMm: Double = precipitationMm,
    val windowWorstWeatherCode: Int? = weatherCode,
)

/**
 * Worst-case weather summary evaluated strictly across the inclusive hour range
 * `startHourIndex..endHourIndex` (ignoring weather before `startHourIndex` or after `endHourIndex`).
 */
data class EvaluatedRangeWeather(
    val startHourIndex: Int,
    val endHourIndex: Int,
    val startHour: EvaluatedHourWeather,
    val endHour: EvaluatedHourWeather,
    val isDualCity: Boolean,
    val minApparentTemperatureC: Double,
    val maxApparentTemperatureC: Double,
    val minTempHourIndex: Int,
    val minTempHourLabel: String,
    val minTempCityName: String?,
    val maxPrecipitationProbability: Int,
    val maxPrecipitationMm: Double,
    val maxRainHourIndex: Int,
    val maxRainHourLabel: String,
    val maxRainCityName: String?,
    val worstWeatherCode: Int?,
    val appearance: CharacterAppearance,
    val recommendation: LayeredOutfitRecommendation? = null,
) {
    val isSingleHour: Boolean
        get() = startHourIndex == endHourIndex

    val durationHours: Int
        get() = (endHourIndex - startHourIndex).coerceAtLeast(0)
}

/**
 * Result of resolving a route's fixed daily time-window against the location's current local time.
 *
 * Used identically by both the main app UI and the home screen widget so a recurring commute
 * window (e.g. `08:00–18:00`) never drifts forward relative to "now":
 * - Before `commuteStartHour`: today's full window `[today start .. today end]`.
 * - During the window: remaining window `[current hour .. today end]`.
 * - After `commuteEndHour`: tomorrow's full window `[tomorrow start .. tomorrow end]`.
 * - If `isRecurringCommute == false` and the window has already ended: sets [fellBackToAuto]
 *   to `true` and resolves to current-hour Auto mode (`0..0`).
 */
data class ResolvedCommuteWindow(
    val startHourIndex: Int,
    val endHourIndex: Int,
    val effectiveStartHourOfDay: Int,
    val effectiveEndHourOfDay: Int,
    val configuredStartHourOfDay: Int,
    val configuredEndHourOfDay: Int,
    val isTomorrow: Boolean,
    val isRecurringCommute: Boolean,
    val fellBackToAuto: Boolean = false,
) {
    val timeRangeLabel: String
        get() = "${CityCombination.formatHourOfDay(effectiveStartHourOfDay)}–${CityCombination.formatHourOfDay(effectiveEndHourOfDay)}"

    val displayLabel: String
        get() = when {
            fellBackToAuto -> "Now"
            isTomorrow -> "Tomorrow $timeRangeLabel"
            else -> timeRangeLabel
        }
}

data class WeatherForecastResult(
    val title: String,
    val subtitle: String?,
    val isDualCity: Boolean,
    val isAutoWeekdayActive: Boolean,
    val activeCombinationId: String?,
    val hours: List<EvaluatedHourWeather>,
    val fetchedAtMillis: Long,
    val utcOffsetSeconds: Int = 0,
    val selectedStartHour: Int = 0,
    val selectedEndHour: Int = 0,
    val resolvedCommuteWindow: ResolvedCommuteWindow? = null,
    val isAutoMode: Boolean = false,
    val autoLocationFallbackNotice: String? = null,
    val isStaleData: Boolean = false,
)
