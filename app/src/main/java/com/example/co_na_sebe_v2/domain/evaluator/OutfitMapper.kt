package com.example.co_na_sebe_v2.domain.evaluator

import androidx.annotation.DrawableRes
import com.example.co_na_sebe_v2.R
import com.example.co_na_sebe_v2.domain.model.AccessoryItem
import com.example.co_na_sebe_v2.domain.model.CharacterAppearance
import com.example.co_na_sebe_v2.domain.model.FootwearLayer
import com.example.co_na_sebe_v2.domain.model.LayeredOutfitRecommendation
import com.example.co_na_sebe_v2.domain.model.OuterShellLayer
import com.example.co_na_sebe_v2.domain.model.OutfitTier
import com.example.co_na_sebe_v2.domain.model.ThermalState
import com.example.co_na_sebe_v2.domain.model.WeatherOverlayType

/**
 * Layered outfit recommendation engine combining:
 * 1. **Base Thermal Layer** ([mapThermalState]): 6-tier thermal state strictly from Open-Meteo
 *    `apparent_temperature`.
 * 2. **WMO Weather Code Overlay Layer** ([evaluateRecommendation]): shell, footwear, accessories,
 *    and severity priority applied on top of the base thermal layer without stripping cold-weather
 *    insulation (`code >= 51 && apparentTemperatureC <= 4°C`—and any `THERMAL_COLD`/`THERMAL_FREEZING`
 *    state `< 5°C`—forces waterproof + insulated outer protection rather than downgrading to a thin
 *    rain shell).
 * 3. **Missing/Unknown WMO Fallback**: when `weatherCode` is `null` or not a recognized WMO code,
 *    falls back strictly to the temperature-based [ThermalState].
 * 4. **3D & Widget Projection**: [CharacterAppearance] (`outfit` + `hasUmbrella`) is derived from
 *    [LayeredOutfitRecommendation] and shared identically by the 3D Filament stage (`Outfit_*` +
 *    `Prop_Umbrella`) and the home screen widget ([widgetDrawableRes]).
 */
object OutfitMapper {

    const val BASE_CHARACTER_NODE = "BaseCharacter_Jan"
    const val UMBRELLA_NODE = "Prop_Umbrella"
    val ALL_OUTFIT_NODES: Set<String> = OutfitTier.entries.map { it.glbNodeName }.toSet()

    // Base ThermalState apparent temperature thresholds (°C)
    const val THERMAL_HOT_MIN_C = 25.0
    const val THERMAL_WARM_MIN_C = 18.0
    const val THERMAL_MILD_MIN_C = 12.0
    const val THERMAL_COOL_MIN_C = 5.0
    const val THERMAL_COLD_MIN_C = 0.0

    // Cold + precipitation protection threshold:
    // Any precipitation/storm code (>= 51) at cold/freezing temperatures (<= 4°C, i.e. < 5.0°C)
    // forces waterproof + insulated outer protection instead of a thin rain shell.
    const val COLD_WET_PROTECTION_MAX_C = 4.0
    const val PRECIPITATION_WMO_MIN_CODE = 51

    // Rain / umbrella thresholds (applied alongside known non-snow WMO codes)
    const val UMBRELLA_PROBABILITY_THRESHOLD = 45
    const val UMBRELLA_PRECIPITATION_MM_THRESHOLD = 0.3

    val CLEAR_WMO_CODES = setOf(0, 1)
    val CLOUDY_WMO_CODES = setOf(2, 3)
    val FOG_WMO_CODES = setOf(45, 48)
    val DRIZZLE_WMO_CODES = setOf(51, 53, 55)
    val FREEZING_PRECIP_WMO_CODES = setOf(56, 57, 66, 67)
    val LIQUID_RAIN_WMO_CODES = setOf(61, 63, 65, 80, 81, 82)
    val SNOW_WMO_CODES = setOf(71, 73, 75, 77, 85, 86)
    val THUNDERSTORM_WMO_CODES = setOf(95, 96, 99)

    val RAIN_WMO_CODES: Set<Int> =
        DRIZZLE_WMO_CODES + FREEZING_PRECIP_WMO_CODES + LIQUID_RAIN_WMO_CODES + THUNDERSTORM_WMO_CODES

    val KNOWN_WMO_CODES: Set<Int> =
        CLEAR_WMO_CODES + CLOUDY_WMO_CODES + FOG_WMO_CODES + RAIN_WMO_CODES + SNOW_WMO_CODES

    fun isKnownWmoCode(weatherCode: Int?): Boolean =
        weatherCode != null && weatherCode in KNOWN_WMO_CODES

    /**
     * Layer 1: Compute base thermal state strictly from Open-Meteo `apparent_temperature`.
     */
    fun mapThermalState(apparentTemperatureC: Double): ThermalState = when {
        apparentTemperatureC >= THERMAL_HOT_MIN_C -> ThermalState.THERMAL_HOT
        apparentTemperatureC >= THERMAL_WARM_MIN_C -> ThermalState.THERMAL_WARM
        apparentTemperatureC >= THERMAL_MILD_MIN_C -> ThermalState.THERMAL_MILD
        apparentTemperatureC >= THERMAL_COOL_MIN_C -> ThermalState.THERMAL_COOL
        apparentTemperatureC >= THERMAL_COLD_MIN_C -> ThermalState.THERMAL_COLD
        else -> ThermalState.THERMAL_FREEZING
    }

    /**
     * Maps the 6-tier [ThermalState] onto the 4 3D GLB / widget [OutfitTier] models.
     */
    fun mapThermalStateToOutfitTier(thermalState: ThermalState): OutfitTier = when (thermalState) {
        ThermalState.THERMAL_HOT,
        ThermalState.THERMAL_WARM,
        -> OutfitTier.SUMMER
        ThermalState.THERMAL_MILD -> OutfitTier.MILD
        ThermalState.THERMAL_COOL -> OutfitTier.COOL
        ThermalState.THERMAL_COLD,
        ThermalState.THERMAL_FREEZING,
        -> OutfitTier.WINTER
    }

    fun mapOutfit(apparentTemperatureC: Double): OutfitTier =
        mapThermalStateToOutfitTier(mapThermalState(apparentTemperatureC))

    /**
     * Full layered evaluation:
     * 1. Base thermal layers derived from [apparentTemperatureC].
     * 2. If [weatherCode] is `null` or unknown, returns strictly the temperature-based thermal
     *    state with `isWmoFallback = true` and no weather overlays.
     * 3. Otherwise applies WMO overlays (shell, footwear, accessories) with cold/wet insulation
     *    protection whenever `code >= 51` at cold/freezing temperatures (`<= 4°C` / `< 5°C`).
     */
    fun evaluateRecommendation(
        apparentTemperatureC: Double,
        precipitationProbability: Int = 0,
        precipitationMm: Double = 0.0,
        weatherCode: Int? = null,
        hasLiquidRainInWindow: Boolean = false,
    ): LayeredOutfitRecommendation {
        val thermalState = mapThermalState(apparentTemperatureC)
        val outfitTier = mapThermalStateToOutfitTier(thermalState)

        // Base thermal defaults (Layer 1)
        var outerShell = when (thermalState) {
            ThermalState.THERMAL_HOT,
            ThermalState.THERMAL_WARM,
            -> OuterShellLayer.NONE
            ThermalState.THERMAL_MILD -> OuterShellLayer.LIGHT_LAYER
            ThermalState.THERMAL_COOL -> OuterShellLayer.MID_JACKET
            ThermalState.THERMAL_COLD,
            ThermalState.THERMAL_FREEZING,
            -> OuterShellLayer.INSULATED_COAT
        }
        var footwear = when (thermalState) {
            ThermalState.THERMAL_HOT,
            ThermalState.THERMAL_WARM,
            -> FootwearLayer.BREATHABLE
            ThermalState.THERMAL_MILD,
            ThermalState.THERMAL_COOL,
            -> FootwearLayer.STANDARD
            ThermalState.THERMAL_COLD -> FootwearLayer.WATER_RESISTANT
            ThermalState.THERMAL_FREEZING -> FootwearLayer.INSULATED_WATERPROOF_BOOTS
        }
        val accessories = linkedSetOf<AccessoryItem>()
        when (thermalState) {
            ThermalState.THERMAL_COLD -> accessories += AccessoryItem.BEANIE
            ThermalState.THERMAL_FREEZING -> {
                accessories += AccessoryItem.BEANIE
                accessories += AccessoryItem.SCARF
                accessories += AccessoryItem.GLOVES
            }
            else -> Unit
        }

        // Fallback rule: missing/null or unknown WMO code -> strictly temperature-based thermal state.
        if (!isKnownWmoCode(weatherCode)) {
            return LayeredOutfitRecommendation(
                thermalState = thermalState,
                weatherOverlay = WeatherOverlayType.NONE,
                outerShell = outerShell,
                footwear = footwear,
                accessories = accessories,
                outfitTier = outfitTier,
                isWmoFallback = true,
            )
        }

        val code = weatherCode!!
        val isColdOrFreezing = apparentTemperatureC <= COLD_WET_PROTECTION_MAX_C ||
            thermalState == ThermalState.THERMAL_COLD ||
            thermalState == ThermalState.THERMAL_FREEZING

        val isSnowOnly = code in SNOW_WMO_CODES && !hasLiquidRainInWindow
        val wetByPrecipMetrics = !isSnowOnly && (
            precipitationProbability >= UMBRELLA_PROBABILITY_THRESHOLD ||
                precipitationMm >= UMBRELLA_PRECIPITATION_MM_THRESHOLD
            )
        val isPrecipitationCode = code >= PRECIPITATION_WMO_MIN_CODE
        val isLiquidRain = code in RAIN_WMO_CODES || hasLiquidRainInWindow || wetByPrecipMetrics

        // Layer 2: WMO weather overlay (severity priority already reflected in worst-case selection)
        val overlayType = when (code) {
            in THUNDERSTORM_WMO_CODES -> WeatherOverlayType.THUNDERSTORM
            in FREEZING_PRECIP_WMO_CODES -> WeatherOverlayType.FREEZING_PRECIPITATION
            in LIQUID_RAIN_WMO_CODES -> WeatherOverlayType.RAIN
            in SNOW_WMO_CODES -> WeatherOverlayType.SNOW
            in DRIZZLE_WMO_CODES -> WeatherOverlayType.DRIZZLE
            in FOG_WMO_CODES -> WeatherOverlayType.FOG
            in CLOUDY_WMO_CODES -> WeatherOverlayType.CLOUDY
            in CLEAR_WMO_CODES -> WeatherOverlayType.CLEAR_SUN
            else -> WeatherOverlayType.NONE
        }

        // Shell overlay:
        // Never replace an insulated winter coat with a thin rain shell when cold/freezing
        // (including `code >= 51 && apparent_temperature <= 4°C`); force waterproof + insulated coat.
        if (isPrecipitationCode || isLiquidRain) {
            outerShell = if (isColdOrFreezing) {
                OuterShellLayer.WATERPROOF_INSULATED_COAT
            } else {
                OuterShellLayer.WATERPROOF_SHELL
            }
        }

        // Footwear overlay:
        if (isPrecipitationCode || isLiquidRain) {
            footwear = when {
                isColdOrFreezing -> FootwearLayer.INSULATED_WATERPROOF_BOOTS
                code in THUNDERSTORM_WMO_CODES ||
                    code in FREEZING_PRECIP_WMO_CODES ||
                    code in SNOW_WMO_CODES ||
                    code in setOf(63, 65, 81, 82) -> FootwearLayer.WATERPROOF_BOOTS
                else -> FootwearLayer.WATER_RESISTANT
            }
        } else if (code == 48 && isColdOrFreezing) {
            // Depositing rime fog in freezing conditions warrants insulated grip footwear
            footwear = FootwearLayer.INSULATED_WATERPROOF_BOOTS
        }

        // Accessories overlay:
        if (isLiquidRain) {
            accessories += AccessoryItem.UMBRELLA
        }
        if ((code in SNOW_WMO_CODES || code in FREEZING_PRECIP_WMO_CODES) && isColdOrFreezing) {
            accessories += AccessoryItem.BEANIE
            accessories += AccessoryItem.SCARF
            accessories += AccessoryItem.GLOVES
        }
        if (code in FOG_WMO_CODES) {
            accessories += AccessoryItem.HIGH_VISIBILITY
        }
        if (code == 0 || (code == 1 && apparentTemperatureC >= THERMAL_MILD_MIN_C)) {
            if (!isLiquidRain) {
                accessories += AccessoryItem.SUNGLASSES
            }
        }

        return LayeredOutfitRecommendation(
            thermalState = thermalState,
            weatherOverlay = overlayType,
            outerShell = outerShell,
            footwear = footwear,
            accessories = accessories,
            outfitTier = outfitTier,
            isWmoFallback = false,
        )
    }

    fun mapAppearance(
        apparentTemperatureC: Double,
        precipitationProbability: Int,
        precipitationMm: Double,
        weatherCode: Int?,
        hasLiquidRainInWindow: Boolean = false,
    ): CharacterAppearance = evaluateRecommendation(
        apparentTemperatureC = apparentTemperatureC,
        precipitationProbability = precipitationProbability,
        precipitationMm = precipitationMm,
        weatherCode = weatherCode,
        hasLiquidRainInWindow = hasLiquidRainInWindow,
    ).appearance

    fun needsUmbrella(
        precipitationProbability: Int,
        precipitationMm: Double,
        weatherCode: Int?,
        hasLiquidRainInWindow: Boolean = false,
    ): Boolean {
        if (!isKnownWmoCode(weatherCode)) return false
        val code = weatherCode!!
        if (code in RAIN_WMO_CODES || hasLiquidRainInWindow) return true
        if (code in SNOW_WMO_CODES) return false
        return precipitationProbability >= UMBRELLA_PROBABILITY_THRESHOLD ||
            precipitationMm >= UMBRELLA_PRECIPITATION_MM_THRESHOLD
    }

    @DrawableRes
    fun widgetDrawableRes(appearance: CharacterAppearance): Int = when (appearance.outfit) {
        OutfitTier.SUMMER -> if (appearance.hasUmbrella) R.drawable.widget_summer_rain else R.drawable.widget_summer
        OutfitTier.MILD -> if (appearance.hasUmbrella) R.drawable.widget_mild_rain else R.drawable.widget_mild
        OutfitTier.COOL -> if (appearance.hasUmbrella) R.drawable.widget_cool_rain else R.drawable.widget_cool
        OutfitTier.WINTER -> if (appearance.hasUmbrella) R.drawable.widget_winter_rain else R.drawable.widget_winter
    }

    /**
     * Explicit WMO severity priority used when selecting the worst-case weather condition across
     * multiple hours or dual-city routes. Missing (`null`) or unknown codes score `-1` so any
     * known WMO observation wins over missing data.
     */
    fun weatherSeverityScore(weatherCode: Int?): Int = when (weatherCode) {
        96, 99 -> 95 // Thunderstorm with hail
        95 -> 90 // Thunderstorm
        67 -> 85 // Heavy freezing rain
        66 -> 82 // Light freezing rain
        57 -> 78 // Dense freezing drizzle
        56 -> 76 // Light freezing drizzle
        65, 82 -> 70 // Heavy rain / violent showers
        75, 86 -> 65 // Heavy snow / heavy snow showers
        63, 81 -> 60 // Moderate rain / moderate showers
        61, 80 -> 55 // Slight rain / slight showers
        71, 73, 77, 85 -> 50 // Snow / snow grains / snow showers
        51, 53, 55 -> 45 // Drizzle
        48 -> 28 // Depositing rime fog
        45 -> 25 // Fog
        3 -> 15 // Overcast
        2 -> 10 // Partly cloudy
        1 -> 5 // Mainly clear
        0 -> 1 // Clear sky
        else -> -1 // Missing / unknown WMO code
    }

    fun weatherSummary(weatherCode: Int?): String? = when (weatherCode) {
        0 -> "Clear"
        1, 2 -> "Partly cloudy"
        3 -> "Overcast"
        45, 48 -> "Fog"
        51, 53, 55 -> "Drizzle"
        56, 57 -> "Freezing drizzle"
        61, 63, 65 -> "Rain"
        66, 67 -> "Freezing rain"
        71, 73, 75, 77 -> "Snow"
        80, 81, 82 -> "Showers"
        85, 86 -> "Snow showers"
        95, 96, 99 -> "Thunderstorm"
        else -> null
    }
}
