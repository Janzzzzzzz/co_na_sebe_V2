package com.example.co_na_sebe_v2

import com.example.co_na_sebe_v2.data.local.AppPreferencesState
import com.example.co_na_sebe_v2.data.local.WeatherCache
import com.example.co_na_sebe_v2.data.location.DeviceLocationResult
import com.example.co_na_sebe_v2.data.remote.NetworkModule
import com.example.co_na_sebe_v2.data.repository.WeatherRepository
import com.example.co_na_sebe_v2.domain.evaluator.CommuteWindowResolver
import com.example.co_na_sebe_v2.domain.evaluator.OutfitMapper
import com.example.co_na_sebe_v2.domain.evaluator.WeatherEvaluator
import com.example.co_na_sebe_v2.domain.evaluator.WeekdayCombinationResolver
import com.example.co_na_sebe_v2.domain.model.ActiveSelection
import com.example.co_na_sebe_v2.domain.model.CityCombination
import com.example.co_na_sebe_v2.domain.model.DayOfWeekUtil
import com.example.co_na_sebe_v2.domain.model.DefaultCombinations
import com.example.co_na_sebe_v2.domain.model.DefaultLocations
import com.example.co_na_sebe_v2.domain.model.DisplayMode
import com.example.co_na_sebe_v2.domain.model.HourlyWeatherPoint
import com.example.co_na_sebe_v2.domain.model.OutfitTier
import com.example.co_na_sebe_v2.domain.model.WeatherForecastResult
import com.example.co_na_sebe_v2.ui.components.formatMinimalDurationLabel
import com.example.co_na_sebe_v2.ui.state.WeatherUiState
import com.example.co_na_sebe_v2.widget.WidgetBitmapTrimmer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class WeatherDomainTests {

    @Test
    fun outfitMapper_mapsApparentTemperatureTiersCorrectly() {
        assertEquals(OutfitTier.SUMMER, OutfitMapper.mapOutfit(25.0)) // THERMAL_HOT
        assertEquals(OutfitTier.SUMMER, OutfitMapper.mapOutfit(21.0)) // THERMAL_WARM
        assertEquals(OutfitTier.SUMMER, OutfitMapper.mapOutfit(18.0)) // THERMAL_WARM
        assertEquals(OutfitTier.MILD, OutfitMapper.mapOutfit(17.9))   // THERMAL_MILD
        assertEquals(OutfitTier.MILD, OutfitMapper.mapOutfit(12.0))   // THERMAL_MILD
        assertEquals(OutfitTier.COOL, OutfitMapper.mapOutfit(11.9))   // THERMAL_COOL
        assertEquals(OutfitTier.COOL, OutfitMapper.mapOutfit(5.0))    // THERMAL_COOL
        assertEquals(OutfitTier.WINTER, OutfitMapper.mapOutfit(4.9))  // THERMAL_COLD
        assertEquals(OutfitTier.WINTER, OutfitMapper.mapOutfit(0.0))  // THERMAL_COLD
        assertEquals(OutfitTier.WINTER, OutfitMapper.mapOutfit(-6.0)) // THERMAL_FREEZING
    }

    @Test
    fun outfitMapper_togglesUmbrellaIndependentlyFromTemperature() {
        val hotRain = OutfitMapper.mapAppearance(
            apparentTemperatureC = 27.0,
            precipitationProbability = 60,
            precipitationMm = 0.0,
            weatherCode = 2,
        )
        assertEquals(OutfitTier.SUMMER, hotRain.outfit)
        assertTrue(hotRain.hasUmbrella)

        val coldDry = OutfitMapper.mapAppearance(
            apparentTemperatureC = -2.0,
            precipitationProbability = 10,
            precipitationMm = 0.0,
            weatherCode = 0,
        )
        assertEquals(OutfitTier.WINTER, coldDry.outfit)
        assertFalse(coldDry.hasUmbrella)

        val rainByCode = OutfitMapper.mapAppearance(
            apparentTemperatureC = 16.0,
            precipitationProbability = 20,
            precipitationMm = 0.1,
            weatherCode = 61,
        )
        assertEquals(OutfitTier.MILD, rainByCode.outfit)
        assertTrue(rainByCode.hasUmbrella)
    }

    @Test
    fun weatherEvaluator_dualCitySelectsColderAndWetterWorstCase() {
        val kolinHour = HourlyWeatherPoint(
            isoTime = "2026-12-16T14:00",
            hourLabel = "14:00",
            apparentTemperatureC = 3.0, // Colder -> WINTER
            temperature2mC = 4.5,
            precipitationProbability = 15,
            precipitationMm = 0.0,
            weatherCode = 2,
        )
        val prahaHour = HourlyWeatherPoint(
            isoTime = "2026-12-16T14:00",
            hourLabel = "14:00",
            apparentTemperatureC = 9.0, // Warmer -> COOL
            temperature2mC = 10.0,
            precipitationProbability = 75, // Wetter -> Umbrella
            precipitationMm = 1.8,
            weatherCode = 61,
        )

        val evaluated = WeatherEvaluator.evaluateDual(
            primary = DefaultLocations.KOLIN,
            primaryPoints = listOf(kolinHour),
            secondary = DefaultLocations.PRAGUE,
            secondaryPoints = listOf(prahaHour),
        )

        assertEquals(1, evaluated.size)
        val combined = evaluated.first()
        assertEquals(3.0, combined.apparentTemperatureC, 0.001)
        assertEquals(75, combined.precipitationProbability)
        assertEquals(1.8, combined.precipitationMm, 0.001)
        assertEquals(61, combined.weatherCode)
        assertEquals(OutfitTier.WINTER, combined.appearance.outfit)
        assertTrue(combined.appearance.hasUmbrella)
        assertEquals("Kolín", combined.colderCityName)
        assertEquals("Praha", combined.wetterCityName)
    }

    @Test
    fun weekdayResolver_activatesMatchingWeekdayCombinationAutomatically() {
        val combinations = listOf(DefaultCombinations.WORK_COMMUTE)
        val manual = ActiveSelection.SingleLocation(DefaultLocations.PRAGUE)

        // Wednesday (ISO 3) matches Mon-Fri work commute
        val wednesday = WeekdayCombinationResolver.resolve(
            autoWeekdayEnabled = true,
            savedCombinations = combinations,
            manualSelection = manual,
            todayIsoWeekday = DayOfWeekUtil.WEDNESDAY,
        )
        assertTrue(wednesday.isAutoWeekdayActive)
        assertTrue(wednesday.selection is ActiveSelection.DualCities)
        assertEquals("Kolín + Praha", (wednesday.selection as ActiveSelection.DualCities).displayTitle)

        // Saturday (ISO 6) does not match Mon-Fri -> falls back to manual selection
        val saturday = WeekdayCombinationResolver.resolve(
            autoWeekdayEnabled = true,
            savedCombinations = combinations,
            manualSelection = manual,
            todayIsoWeekday = DayOfWeekUtil.SATURDAY,
        )
        assertFalse(saturday.isAutoWeekdayActive)
        assertEquals(manual, saturday.selection)

        // Manual override with auto disabled ignores weekday match
        val manualOverride = WeekdayCombinationResolver.resolve(
            autoWeekdayEnabled = false,
            savedCombinations = combinations,
            manualSelection = manual,
            todayIsoWeekday = DayOfWeekUtil.WEDNESDAY,
        )
        assertFalse(manualOverride.isAutoWeekdayActive)
        assertEquals(manual, manualOverride.selection)
    }

    @Test
    fun dayOfWeekFormatting_formatsRangesCleanly() {
        assertEquals("Mon–Fri", DayOfWeekUtil.formatWeekdays(DayOfWeekUtil.WORKDAYS))
        assertEquals("Sat–Sun", DayOfWeekUtil.formatWeekdays(DayOfWeekUtil.WEEKEND))
        assertEquals("Every day", DayOfWeekUtil.formatWeekdays(DayOfWeekUtil.ALL_DAYS.toSet()))
        assertEquals("Manual only", DayOfWeekUtil.formatWeekdays(emptySet()))
        assertEquals(
            "Mon, Wed, Fri",
            DayOfWeekUtil.formatWeekdays(setOf(DayOfWeekUtil.MONDAY, DayOfWeekUtil.WEDNESDAY, DayOfWeekUtil.FRIDAY)),
        )
    }

    @Test
    fun weatherCache_slices24RollingHoursFrom48HourForecast() {
        val points = (0 until 48).map { idx ->
            val day = if (idx < 24) 16 else 17
            val hour = idx % 24
            val hh = String.format(java.util.Locale.US, "%02d", hour)
            HourlyWeatherPoint(
                isoTime = "2026-12-${day}T$hh:00",
                hourLabel = "$hh:00",
                apparentTemperatureC = 10.0,
                temperature2mC = 10.0,
                precipitationProbability = 0,
                precipitationMm = 0.0,
                weatherCode = 0,
            )
        }
        // 2026-12-16T13:30:00Z + 3600s (UTC+1) = 2026-12-16T14:30 local -> starts at 14:00
        val utcMillis = 1797427800_000L // 2026-12-16T13:30:00Z
        val sliced = WeatherCache.sliceRolling24Hours(
            allPoints = points,
            utcOffsetSeconds = 3600,
            nowMillis = utcMillis,
        )
        assertEquals(24, sliced.size)
        assertEquals("2026-12-16T14:00", sliced.first().isoTime)
        assertEquals("2026-12-17T13:00", sliced.last().isoTime)
    }

    @Test
    fun outfitMapper_mapsAllEightStatesToExactWidgetDrawables() {
        assertEquals(
            R.drawable.widget_summer,
            OutfitMapper.widgetDrawableRes(com.example.co_na_sebe_v2.domain.model.CharacterAppearance(OutfitTier.SUMMER, false)),
        )
        assertEquals(
            R.drawable.widget_summer_rain,
            OutfitMapper.widgetDrawableRes(com.example.co_na_sebe_v2.domain.model.CharacterAppearance(OutfitTier.SUMMER, true)),
        )
        assertEquals(
            R.drawable.widget_mild,
            OutfitMapper.widgetDrawableRes(com.example.co_na_sebe_v2.domain.model.CharacterAppearance(OutfitTier.MILD, false)),
        )
        assertEquals(
            R.drawable.widget_mild_rain,
            OutfitMapper.widgetDrawableRes(com.example.co_na_sebe_v2.domain.model.CharacterAppearance(OutfitTier.MILD, true)),
        )
        assertEquals(
            R.drawable.widget_cool,
            OutfitMapper.widgetDrawableRes(com.example.co_na_sebe_v2.domain.model.CharacterAppearance(OutfitTier.COOL, false)),
        )
        assertEquals(
            R.drawable.widget_cool_rain,
            OutfitMapper.widgetDrawableRes(com.example.co_na_sebe_v2.domain.model.CharacterAppearance(OutfitTier.COOL, true)),
        )
        assertEquals(
            R.drawable.widget_winter,
            OutfitMapper.widgetDrawableRes(com.example.co_na_sebe_v2.domain.model.CharacterAppearance(OutfitTier.WINTER, false)),
        )
        assertEquals(
            R.drawable.widget_winter_rain,
            OutfitMapper.widgetDrawableRes(com.example.co_na_sebe_v2.domain.model.CharacterAppearance(OutfitTier.WINTER, true)),
        )
    }

    @Test
    fun weatherEvaluator_singleCityCumulativeWindowHandlesFluctuatingTempsAndRain() {
        // Hour 0 (08:00): 22°C dry -> SUMMER, no umbrella
        // Hour 1 (09:00): 10°C dry -> COOL, no umbrella (min in 0..1 = 10°C)
        // Hour 2 (10:00): 26°C dry -> still COOL, no umbrella (min in 0..2 = 10°C at 09:00)
        // Hour 3 (11:00): 25°C 60% rain -> still COOL + Umbrella (min = 10°C, max rain = 60%)
        // Hour 4 (12:00): 3°C 10% dry -> WINTER + Umbrella (min = 3°C, max rain still 60% from 11:00)
        // Hour 5 (13:00): 27°C 5% dry -> still WINTER + Umbrella (min = 3°C at 12:00, max rain = 60%)
        val points = listOf(
            HourlyWeatherPoint("2026-12-16T08:00", "08:00", 22.0, 22.0, 10, 0.0, 0),
            HourlyWeatherPoint("2026-12-16T09:00", "09:00", 10.0, 11.0, 15, 0.0, 2),
            HourlyWeatherPoint("2026-12-16T10:00", "10:00", 26.0, 25.0, 5, 0.0, 0),
            HourlyWeatherPoint("2026-12-16T11:00", "11:00", 25.0, 24.0, 60, 1.4, 61),
            HourlyWeatherPoint("2026-12-16T12:00", "12:00", 3.0, 4.0, 10, 0.0, 3),
            HourlyWeatherPoint("2026-12-16T13:00", "13:00", 27.0, 26.0, 5, 0.0, 0),
        )

        val evaluated = WeatherEvaluator.evaluateSingle(points)
        assertEquals(6, evaluated.size)

        // Hour 0: current snapshot only
        assertEquals(22.0, evaluated[0].apparentTemperatureC, 0.001)
        assertEquals(22.0, evaluated[0].windowMinApparentTemperatureC, 0.001)
        assertEquals(OutfitTier.SUMMER, evaluated[0].appearance.outfit)
        assertFalse(evaluated[0].appearance.hasUmbrella)

        // Hour 1: drops to 10°C -> COOL
        assertEquals(10.0, evaluated[1].apparentTemperatureC, 0.001)
        assertEquals(10.0, evaluated[1].windowMinApparentTemperatureC, 0.001)
        assertEquals(OutfitTier.COOL, evaluated[1].appearance.outfit)
        assertFalse(evaluated[1].appearance.hasUmbrella)

        // Hour 2: warms to 26°C, but 0..2 minimum is 10°C at 09:00 -> stays COOL
        assertEquals(26.0, evaluated[2].apparentTemperatureC, 0.001)
        assertEquals(10.0, evaluated[2].windowMinApparentTemperatureC, 0.001)
        assertEquals(1, evaluated[2].windowMinTempHourIndex)
        assertEquals("09:00", evaluated[2].windowMinTempHourLabel)
        assertEquals(OutfitTier.COOL, evaluated[2].appearance.outfit)
        assertFalse(evaluated[2].appearance.hasUmbrella)

        // Hour 3: rain arrives -> COOL + Umbrella
        assertEquals(OutfitTier.COOL, evaluated[3].appearance.outfit)
        assertTrue(evaluated[3].appearance.hasUmbrella)
        assertEquals(60, evaluated[3].windowMaxPrecipitationProbability)
        assertEquals(1.4, evaluated[3].windowMaxPrecipitationMm, 0.001)

        // Hour 4: drops to 3°C, rain stops -> WINTER + Umbrella (retained from 11:00)
        assertEquals(3.0, evaluated[4].apparentTemperatureC, 0.001)
        assertEquals(3.0, evaluated[4].windowMinApparentTemperatureC, 0.001)
        assertEquals(4, evaluated[4].windowMinTempHourIndex)
        assertEquals(OutfitTier.WINTER, evaluated[4].appearance.outfit)
        assertTrue(evaluated[4].appearance.hasUmbrella)

        // Hour 5: warms back to 27°C & dry -> still WINTER + Umbrella across 0..5,
        // while main readout still shows 27°C and 5% rain
        assertEquals(27.0, evaluated[5].apparentTemperatureC, 0.001)
        assertEquals(5, evaluated[5].precipitationProbability)
        assertEquals(3.0, evaluated[5].windowMinApparentTemperatureC, 0.001)
        assertEquals("12:00", evaluated[5].windowMinTempHourLabel)
        assertEquals(60, evaluated[5].windowMaxPrecipitationProbability)
        assertEquals(OutfitTier.WINTER, evaluated[5].appearance.outfit)
        assertTrue(evaluated[5].appearance.hasUmbrella)

        // Scrubbing back to Hour 0 returns to current-only appearance (matches widget)
        assertEquals(OutfitTier.SUMMER, evaluated[0].appearance.outfit)
        assertFalse(evaluated[0].appearance.hasUmbrella)
    }

    @Test
    fun weatherEvaluator_dualCityCumulativeWindowCombinesWorstAcrossHoursAndBothCities() {
        val kolinPoints = listOf(
            HourlyWeatherPoint("2026-12-16T08:00", "08:00", 18.0, 18.0, 10, 0.0, 1),
            HourlyWeatherPoint("2026-12-16T09:00", "09:00", 4.0, 5.0, 10, 0.0, 2),   // Coldest leg (WINTER)
            HourlyWeatherPoint("2026-12-16T10:00", "10:00", 23.0, 23.0, 5, 0.0, 0),
            HourlyWeatherPoint("2026-12-16T11:00", "11:00", 25.0, 25.0, 0, 0.0, 0),
        )
        val prahaPoints = listOf(
            HourlyWeatherPoint("2026-12-16T08:00", "08:00", 17.0, 17.0, 15, 0.0, 1),
            HourlyWeatherPoint("2026-12-16T09:00", "09:00", 16.0, 16.0, 15, 0.0, 2),
            HourlyWeatherPoint("2026-12-16T10:00", "10:00", 24.0, 24.0, 75, 2.0, 63), // Wettest leg (Umbrella)
            HourlyWeatherPoint("2026-12-16T11:00", "11:00", 26.0, 26.0, 5, 0.0, 0),
        )

        val evaluated = WeatherEvaluator.evaluateDual(
            primary = DefaultLocations.KOLIN,
            primaryPoints = kolinPoints,
            secondary = DefaultLocations.PRAGUE,
            secondaryPoints = prahaPoints,
        )

        assertEquals(4, evaluated.size)

        // Hour 0 (Now): 17°C in Praha, dry -> MILD, no umbrella
        assertEquals(17.0, evaluated[0].apparentTemperatureC, 0.001)
        assertEquals(OutfitTier.MILD, evaluated[0].appearance.outfit)
        assertFalse(evaluated[0].appearance.hasUmbrella)

        // Hour 1: Kolín drops to 4°C -> WINTER, no umbrella
        assertEquals(4.0, evaluated[1].apparentTemperatureC, 0.001)
        assertEquals(OutfitTier.WINTER, evaluated[1].appearance.outfit)
        assertFalse(evaluated[1].appearance.hasUmbrella)

        // Hour 2: Both warm (23°C/24°C), Praha rains 75% -> WINTER (from Kolín at 09:00) + Umbrella (Praha at 10:00)
        assertEquals(23.0, evaluated[2].apparentTemperatureC, 0.001)
        assertEquals(4.0, evaluated[2].windowMinApparentTemperatureC, 0.001)
        assertEquals(75, evaluated[2].windowMaxPrecipitationProbability)
        assertEquals(OutfitTier.WINTER, evaluated[2].appearance.outfit)
        assertTrue(evaluated[2].appearance.hasUmbrella)

        // Hour 3: Both 25°C/26°C & dry -> still WINTER + Umbrella across 0..3
        assertEquals(25.0, evaluated[3].apparentTemperatureC, 0.001)
        assertEquals(5, evaluated[3].precipitationProbability)
        assertEquals(4.0, evaluated[3].windowMinApparentTemperatureC, 0.001)
        assertEquals("09:00", evaluated[3].windowMinTempHourLabel)
        assertEquals(75, evaluated[3].windowMaxPrecipitationProbability)
        assertEquals(2.0, evaluated[3].windowMaxPrecipitationMm, 0.001)
        assertEquals(OutfitTier.WINTER, evaluated[3].appearance.outfit)
        assertTrue(evaluated[3].appearance.hasUmbrella)
    }

    @Test
    fun weatherEvaluator_10to20to10to26WindowKeepsColdestOutfitAndMaxRainAndMatchesWidget() {
        // Explicit horizon scenario: 10°C -> 20°C -> 10°C -> 26°C across 0..3
        val singleCityPoints = listOf(
            HourlyWeatherPoint("2026-12-16T08:00", "08:00", 10.0, 11.0, 10, 0.0, 1),
            HourlyWeatherPoint("2026-12-16T09:00", "09:00", 20.0, 20.0, 65, 1.2, 61),
            HourlyWeatherPoint("2026-12-16T10:00", "10:00", 10.0, 11.0, 15, 0.0, 2),
            HourlyWeatherPoint("2026-12-16T11:00", "11:00", 26.0, 25.0, 5, 0.0, 0),
        )

        val singleEvaluated = WeatherEvaluator.evaluateSingle(singleCityPoints)
        assertEquals(4, singleEvaluated.size)

        // Hour 0 (0..0): 10°C, dry -> COOL, no umbrella; widget default window matches hour 0
        assertEquals(10.0, singleEvaluated[0].apparentTemperatureC, 0.001)
        assertEquals(10.0, singleEvaluated[0].windowMinApparentTemperatureC, 0.001)
        assertEquals(OutfitTier.COOL, singleEvaluated[0].appearance.outfit)
        assertFalse(singleEvaluated[0].appearance.hasUmbrella)
        assertEquals(singleEvaluated[0].appearance, WeatherEvaluator.defaultWindowAppearance(singleEvaluated))

        // Hour 1 (0..1): end hour is 20°C + rain 65%, min in 0..1 is 10°C -> COOL + Umbrella
        assertEquals(20.0, singleEvaluated[1].apparentTemperatureC, 0.001)
        assertEquals(10.0, singleEvaluated[1].windowMinApparentTemperatureC, 0.001)
        assertEquals(OutfitTier.COOL, singleEvaluated[1].appearance.outfit)
        assertTrue(singleEvaluated[1].appearance.hasUmbrella)

        // Hour 2 (0..2): dips back to 10°C, dry -> COOL + Umbrella (rain from 09:00 retained)
        assertEquals(10.0, singleEvaluated[2].apparentTemperatureC, 0.001)
        assertEquals(10.0, singleEvaluated[2].windowMinApparentTemperatureC, 0.001)
        assertEquals(OutfitTier.COOL, singleEvaluated[2].appearance.outfit)
        assertTrue(singleEvaluated[2].appearance.hasUmbrella)

        // Hour 3 (0..3): warms to 26°C & dry -> still COOL (10°C min in 0..3) + Umbrella (65% max in 0..3)
        assertEquals(26.0, singleEvaluated[3].apparentTemperatureC, 0.001)
        assertEquals(10.0, singleEvaluated[3].windowMinApparentTemperatureC, 0.001)
        assertEquals(65, singleEvaluated[3].windowMaxPrecipitationProbability)
        assertEquals(1.2, singleEvaluated[3].windowMaxPrecipitationMm, 0.001)
        assertEquals(OutfitTier.COOL, singleEvaluated[3].appearance.outfit)
        assertTrue(singleEvaluated[3].appearance.hasUmbrella)

        // Dual-city variant: Kolín dips to 10°C while Praha stays warmer (16..26°C)
        val prahaWarmerPoints = listOf(
            HourlyWeatherPoint("2026-12-16T08:00", "08:00", 16.0, 16.0, 5, 0.0, 0),
            HourlyWeatherPoint("2026-12-16T09:00", "09:00", 22.0, 22.0, 10, 0.0, 1),
            HourlyWeatherPoint("2026-12-16T10:00", "10:00", 18.0, 18.0, 10, 0.0, 1),
            HourlyWeatherPoint("2026-12-16T11:00", "11:00", 26.0, 26.0, 0, 0.0, 0),
        )
        val dualEvaluated = WeatherEvaluator.evaluateDual(
            primary = DefaultLocations.KOLIN,
            primaryPoints = singleCityPoints,
            secondary = DefaultLocations.PRAGUE,
            secondaryPoints = prahaWarmerPoints,
        )

        assertEquals(26.0, dualEvaluated[3].apparentTemperatureC, 0.001)
        assertEquals(10.0, dualEvaluated[3].windowMinApparentTemperatureC, 0.001)
        assertEquals("Kolín", dualEvaluated[3].windowMinTempCityName)
        assertEquals(OutfitTier.COOL, dualEvaluated[3].appearance.outfit)
        assertTrue(dualEvaluated[3].appearance.hasUmbrella)
        assertEquals(dualEvaluated[0].appearance, WeatherEvaluator.defaultWindowAppearance(dualEvaluated))
    }

    @Test
    fun widgetHorizonEvaluation_matches10HourSliderWindowExactly() {
        // Hour 0 is warm & dry (24°C, SUMMER, no umbrella), but within a 10-hour window (0..10):
        // - Hour 6 dips to 8°C (COOL)
        // - Hour 8 has 70% rain (Umbrella)
        // - Hour 10 warms back up to 23°C & dry
        // - Hour 15 (outside 0..10) drops to -2°C (WINTER) -> must NOT affect 0..10 horizon!
        val points = List(24) { idx ->
            val hh = String.format(java.util.Locale.US, "%02d", idx)
            val temp = when (idx) {
                6 -> 8.0
                15 -> -2.0
                else -> 24.0
            }
            val rainProb = if (idx == 8) 70 else 5
            val precipMm = if (idx == 8) 1.5 else 0.0
            val code = if (idx == 8) 61 else 0
            HourlyWeatherPoint("2026-12-16T$hh:00", "$hh:00", temp, temp, rainProb, precipMm, code)
        }

        val evaluated = WeatherEvaluator.evaluateSingle(points)
        val horizonHours = 10

        // App UI state at selectedStartHour = 0, selectedEndHour = 10
        val uiState = com.example.co_na_sebe_v2.ui.state.WeatherUiState(
            isLoading = false,
            forecast = com.example.co_na_sebe_v2.domain.model.WeatherForecastResult(
                title = "Praha",
                subtitle = null,
                isDualCity = false,
                isAutoWeekdayActive = false,
                activeCombinationId = null,
                hours = evaluated,
                fetchedAtMillis = 0L,
                selectedStartHour = 0,
                selectedEndHour = horizonHours,
            ),
            selectedStartHour = 0,
            selectedEndHour = horizonHours,
        )

        // Widget evaluation reading the persisted 0..10 range
        val widgetAppearance = WeatherEvaluator.appearanceForRange(
            hours = evaluated,
            startHour = 0,
            endHour = horizonHours,
        )!!

        // App and widget match identically: COOL (8°C at hour 6) + Umbrella (70% at hour 8),
        // ignoring hour 15's -2°C outside the 0..10 window, and differing from hour 0's SUMMER dry.
        assertEquals(uiState.targetAppearance, widgetAppearance)
        assertEquals(OutfitTier.COOL, widgetAppearance.outfit)
        assertTrue(widgetAppearance.hasUmbrella)
        assertEquals(R.drawable.widget_cool_rain, OutfitMapper.widgetDrawableRes(widgetAppearance))

        // Confirm hour 0 alone would have been SUMMER dry (proving widget uses 0..10, not hour 0)
        assertEquals(OutfitTier.SUMMER, evaluated[0].appearance.outfit)
        assertFalse(evaluated[0].appearance.hasUmbrella)
    }

    @Test
    fun widgetDualCityHorizon_switchesFromCoolAtHour0ToWinterAcrossSelectedHorizon() {
        // Real-world "práce" (Kolín + Praha) scenario:
        // Hour 0 (14:00): Kolín 6.6°C, Praha 5.5°C -> COOL (orange jacket)
        // Hour 1 (15:00): Kolín 6.8°C, Praha 5.3°C -> COOL
        // Hour 2 (16:00): Kolín 6.1°C, Praha 5.4°C -> COOL
        // Hour 3 (17:00): Kolín 4.8°C, Praha 4.9°C -> WINTER (parka + beanie)
        // Hour 4 (18:00): Kolín 3.7°C, Praha 4.3°C -> WINTER
        val kolin = listOf(
            HourlyWeatherPoint("2026-12-16T14:00", "14:00", 6.6, 8.6, 0, 0.0, 2),
            HourlyWeatherPoint("2026-12-16T15:00", "15:00", 6.8, 8.5, 0, 0.0, 3),
            HourlyWeatherPoint("2026-12-16T16:00", "16:00", 6.1, 7.9, 0, 0.0, 2),
            HourlyWeatherPoint("2026-12-16T17:00", "17:00", 4.8, 6.6, 0, 0.0, 2),
            HourlyWeatherPoint("2026-12-16T18:00", "18:00", 3.7, 5.8, 0, 0.0, 2),
        )
        val praha = listOf(
            HourlyWeatherPoint("2026-12-16T14:00", "14:00", 5.5, 8.2, 0, 0.0, 3),
            HourlyWeatherPoint("2026-12-16T15:00", "15:00", 5.3, 7.9, 0, 0.0, 2),
            HourlyWeatherPoint("2026-12-16T16:00", "16:00", 5.4, 7.7, 0, 0.0, 2),
            HourlyWeatherPoint("2026-12-16T17:00", "17:00", 4.9, 7.1, 0, 0.0, 1),
            HourlyWeatherPoint("2026-12-16T18:00", "18:00", 4.3, 6.3, 0, 0.0, 2),
        )

        val evaluated = WeatherEvaluator.evaluateDual(
            primary = DefaultLocations.KOLIN,
            primaryPoints = kolin,
            secondary = DefaultLocations.PRAGUE,
            secondaryPoints = praha,
        )

        val hour0Appearance = WeatherEvaluator.appearanceForRange(evaluated, 0, 0)!!
        assertEquals(OutfitTier.COOL, hour0Appearance.outfit)
        assertEquals(R.drawable.widget_cool, OutfitMapper.widgetDrawableRes(hour0Appearance))

        val horizon4Appearance = WeatherEvaluator.appearanceForRange(evaluated, 0, 4)!!
        assertEquals(OutfitTier.WINTER, horizon4Appearance.outfit)
        assertEquals(R.drawable.widget_winter, OutfitMapper.widgetDrawableRes(horizon4Appearance))
    }

    @Test
    fun rangeEvaluation_futureWindow6To11IgnoresEarlyRainAndColdBeforeDeparture() {
        // 25 slots: 0 (14:00 / Now) .. 24 (14:00 tomorrow / +24h)
        // - Hours 0..5 (before departure at +6h): freezing 1°C + heavy 85% rain (WMO 63)
        // - Hours 6..11 (20:00..01:00): dry (<=10% rain), temps 16°C -> 10°C (at +8h) -> 15°C -> COOL, NO umbrella
        // - Hours 12..24 (after return at +11h): -4°C + 90% rain -> must NOT affect 6..11
        val points = List(WeatherEvaluator.FORECAST_HOURS) { idx ->
            val hourOfDay = (14 + idx) % 24
            val day = if (14 + idx < 24) 16 else 17
            val hh = String.format(java.util.Locale.US, "%02d", hourOfDay)
            val temp = when {
                idx in 0..5 -> 1.0
                idx == 8 -> 10.0
                idx in 6..11 -> 16.0
                else -> -4.0
            }
            val rainProb = when {
                idx in 0..5 -> 85
                idx in 6..11 -> 10
                else -> 90
            }
            val precipMm = when {
                idx in 0..5 -> 3.2
                idx in 6..11 -> 0.0
                else -> 4.0
            }
            val code = if (idx in 6..11) 2 else 63
            HourlyWeatherPoint("2026-12-${day}T$hh:00", "$hh:00", temp, temp, rainProb, precipMm, code)
        }

        val evaluated = WeatherEvaluator.evaluateSingle(points)
        assertEquals(25, evaluated.size)

        // Contrast: 0..11 WOULD include the early freezing rain -> WINTER + Umbrella
        val fromNowRange = WeatherEvaluator.evaluateRange(evaluated, 0, 11)!!
        assertEquals(OutfitTier.WINTER, fromNowRange.appearance.outfit)
        assertTrue(fromNowRange.appearance.hasUmbrella)

        // Future window +6h..+11h strictly ignores 0..5 and 12..24 -> COOL + NO Umbrella
        val futureRange = WeatherEvaluator.evaluateRange(evaluated, 6, 11)!!
        assertEquals(6, futureRange.startHourIndex)
        assertEquals(11, futureRange.endHourIndex)
        assertEquals(5, futureRange.durationHours)
        assertFalse(futureRange.isSingleHour)
        assertEquals(10.0, futureRange.minApparentTemperatureC, 0.001)
        assertEquals(16.0, futureRange.maxApparentTemperatureC, 0.001)
        assertEquals(8, futureRange.minTempHourIndex)
        assertEquals("22:00", futureRange.minTempHourLabel)
        assertEquals(10, futureRange.maxPrecipitationProbability)
        assertEquals(0.0, futureRange.maxPrecipitationMm, 0.001)
        assertEquals(OutfitTier.COOL, futureRange.appearance.outfit)
        assertFalse(futureRange.appearance.hasUmbrella)
        assertEquals(R.drawable.widget_cool, OutfitMapper.widgetDrawableRes(futureRange.appearance))

        // App UI state and widget helper match identically for 6..11
        val uiState = com.example.co_na_sebe_v2.ui.state.WeatherUiState(
            isLoading = false,
            forecast = com.example.co_na_sebe_v2.domain.model.WeatherForecastResult(
                title = "Praha",
                subtitle = null,
                isDualCity = false,
                isAutoWeekdayActive = false,
                activeCombinationId = null,
                hours = evaluated,
                fetchedAtMillis = 0L,
                selectedStartHour = 6,
                selectedEndHour = 11,
            ),
            selectedStartHour = 6,
            selectedEndHour = 11,
        )
        assertEquals(futureRange.appearance, uiState.targetAppearance)
        assertEquals(futureRange.appearance, WeatherEvaluator.appearanceForRange(evaluated, 6, 11))

        // Range header formatting displays clean clock time + duration without redundant +Xh prefixes
        assertEquals(
            "20:00 – 01:00 · 5h",
            com.example.co_na_sebe_v2.ui.components.formatRangeHeaderLabel(evaluated, 6, 11),
        )
        assertEquals(
            "23:00 – 06:00 · 7h",
            com.example.co_na_sebe_v2.ui.components.formatRangeHeaderLabel(evaluated, 9, 16),
        )
        assertEquals(
            "20:00",
            com.example.co_na_sebe_v2.ui.components.formatRangeHeaderLabel(evaluated, 6, 6),
        )
        assertEquals(
            "Now · 14:00",
            com.example.co_na_sebe_v2.ui.components.formatRangeHeaderLabel(evaluated, 0, 0),
        )
    }

    @Test
    fun rangeEvaluation_dualCityFutureWindowIgnoresEarlyRainAndPicksWorstWithinRange() {
        // Early rain at +2h in Praha (80%) must be ignored when range is +6h..+11h.
        // Inside +6h..+11h: Kolín drops to 4.0°C (WINTER) at +9h while Praha stays 16°C, both dry.
        val kolinPoints = List(WeatherEvaluator.FORECAST_HOURS) { idx ->
            val hh = String.format(java.util.Locale.US, "%02d", (14 + idx) % 24)
            val temp = if (idx == 9) 4.0 else 17.0
            HourlyWeatherPoint("2026-12-16T$hh:00", "$hh:00", temp, temp, 5, 0.0, 1)
        }
        val prahaPoints = List(WeatherEvaluator.FORECAST_HOURS) { idx ->
            val hh = String.format(java.util.Locale.US, "%02d", (14 + idx) % 24)
            val rain = if (idx == 2) 80 else 10
            val mm = if (idx == 2) 2.5 else 0.0
            val code = if (idx == 2) 63 else 1
            HourlyWeatherPoint("2026-12-16T$hh:00", "$hh:00", 16.0, 16.0, rain, mm, code)
        }

        val evaluated = WeatherEvaluator.evaluateDual(
            primary = DefaultLocations.KOLIN,
            primaryPoints = kolinPoints,
            secondary = DefaultLocations.PRAGUE,
            secondaryPoints = prahaPoints,
        )

        val range = WeatherEvaluator.evaluateRange(evaluated, 6, 11)!!
        assertEquals(4.0, range.minApparentTemperatureC, 0.001)
        assertEquals("Kolín", range.minTempCityName)
        assertEquals(OutfitTier.WINTER, range.appearance.outfit)
        assertFalse(range.appearance.hasUmbrella)
        assertEquals(R.drawable.widget_winter, OutfitMapper.widgetDrawableRes(range.appearance))

        // Confirm 0..11 would have triggered umbrella because of Praha's rain at +2h
        assertTrue(WeatherEvaluator.appearanceForRange(evaluated, 0, 11)!!.hasUmbrella)
    }

    @Test
    fun weatherCache_slices25RollingSlotsFor0Through24Range() {
        val points = (0 until 48).map { idx ->
            val day = if (idx < 24) 16 else 17
            val hour = idx % 24
            val hh = String.format(java.util.Locale.US, "%02d", hour)
            HourlyWeatherPoint(
                isoTime = "2026-12-${day}T$hh:00",
                hourLabel = "$hh:00",
                apparentTemperatureC = 10.0,
                temperature2mC = 10.0,
                precipitationProbability = 0,
                precipitationMm = 0.0,
                weatherCode = 0,
            )
        }
        val utcMillis = 1797427800_000L // 2026-12-16T13:30:00Z + 1h = 14:30 local -> starts 14:00
        val sliced = WeatherCache.sliceRollingForecast(
            allPoints = points,
            utcOffsetSeconds = 3600,
            nowMillis = utcMillis,
            slotCount = WeatherEvaluator.FORECAST_HOURS,
        )
        assertEquals(25, sliced.size)
        assertEquals("2026-12-16T14:00", sliced.first().isoTime)
        assertEquals("2026-12-17T14:00", sliced.last().isoTime)
    }

    @Test
    fun displayMode_parsesStoredNamesAndDefaultsSafely() {
        assertEquals(DisplayMode.MINIMAL, DisplayMode.fromStoredName("MINIMAL"))
        assertEquals(DisplayMode.DETAILED, DisplayMode.fromStoredName("DETAILED"))
        assertEquals(DisplayMode.DETAILED, DisplayMode.fromStoredName(null))
        assertEquals(DisplayMode.DETAILED, DisplayMode.fromStoredName("UNKNOWN"))
    }

    @Test
    fun minimalDurationLabel_formatsNowOrDurationOnly() {
        assertEquals("Now", formatMinimalDurationLabel(0))
        assertEquals("+5h", formatMinimalDurationLabel(5))
        assertEquals("+24h", formatMinimalDurationLabel(24))
    }

    @Test
    fun minimalMode_anchorsEvaluationAtZeroWhileDetailedKeepsStartHour() {
        val rawHours = (0 until WeatherEvaluator.FORECAST_HOURS).map { idx ->
            HourlyWeatherPoint(
                isoTime = "2026-12-16T${String.format(java.util.Locale.US, "%02d", idx % 24)}:00",
                hourLabel = "${String.format(java.util.Locale.US, "%02d", idx % 24)}:00",
                apparentTemperatureC = if (idx == 2) 3.0 else 16.0,
                temperature2mC = if (idx == 2) 4.0 else 17.0,
                precipitationProbability = if (idx == 2) 85 else 0,
                precipitationMm = if (idx == 2) 2.5 else 0.0,
                weatherCode = if (idx == 2) 63 else 1,
            )
        }
        val evaluated = WeatherEvaluator.evaluateSingle(rawHours)
        val forecast = com.example.co_na_sebe_v2.domain.model.WeatherForecastResult(
            title = "Praha",
            subtitle = null,
            isDualCity = false,
            isAutoWeekdayActive = false,
            activeCombinationId = null,
            hours = evaluated,
            fetchedAtMillis = 0L,
            selectedStartHour = 6,
            selectedEndHour = 11,
        )

        val detailedState = WeatherUiState(
            isLoading = false,
            forecast = forecast,
            selectedStartHour = 6,
            selectedEndHour = 11,
            displayMode = DisplayMode.DETAILED,
        )
        assertEquals(6, detailedState.effectiveStartHour)
        assertEquals(OutfitTier.MILD, detailedState.targetAppearance.outfit)
        assertFalse(detailedState.targetAppearance.hasUmbrella)

        val minimalState = detailedState.copy(displayMode = DisplayMode.MINIMAL)
        assertEquals(0, minimalState.effectiveStartHour)
        assertEquals(OutfitTier.WINTER, minimalState.targetAppearance.outfit)
        assertTrue(minimalState.targetAppearance.hasUmbrella)
    }

    private fun localTimeMillis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        utcOffsetSeconds: Int = 3600,
    ): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(year, month - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis - utcOffsetSeconds * 1000L
    }

    private fun build72HourForecast(
        weatherForSlot: (dayOffset: Int, hourOfDay: Int) -> Pair<Double, Int>,
    ): List<HourlyWeatherPoint> {
        return (0 until 72).map { idx ->
            val dayOffset = idx / 24
            val day = 16 + dayOffset
            val hour = idx % 24
            val hh = String.format(Locale.US, "%02d", hour)
            val (apparentTemp, rainProb) = weatherForSlot(dayOffset, hour)
            val isWet = rainProb >= 50
            HourlyWeatherPoint(
                isoTime = "2026-12-${day}T$hh:00",
                hourLabel = "$hh:00",
                apparentTemperatureC = apparentTemp,
                temperature2mC = apparentTemp,
                precipitationProbability = rainProb,
                precipitationMm = if (isWet) 2.0 else 0.0,
                weatherCode = if (isWet) 63 else 1,
            )
        }
    }

    @Test
    fun commuteWindow_beforeStart_0630_evaluatesToday0800To1800() {
        val utcOffset = 3600 // UTC+1 (Prague / Kolín)
        val nowMillis = localTimeMillis(2026, 12, 16, 6, 30, utcOffset)
        val commuteRoute = DefaultCombinations.WORK_COMMUTE.copy(
            isRecurringCommute = true,
            commuteStartHour = 8,
            commuteEndHour = 18,
        )

        // Before 08:00 (06:00-07:00) and after 18:00 (19:00+): freezing + heavy rain
        // Inside 08:00..18:00 today: dry, dips to 10°C (COOL) at 13:00
        val kolin72h = build72HourForecast { dayOffset, hour ->
            if (dayOffset == 0 && hour in 8..18) {
                (if (hour == 13) 10.0 else 16.0) to 5
            } else {
                -2.0 to 90
            }
        }
        val praha72h = build72HourForecast { dayOffset, hour ->
            if (dayOffset == 0 && hour in 8..18) 17.0 to 10 else -1.0 to 85
        }

        val kolinRolling = WeatherCache.sliceRollingForecast(
            allPoints = kolin72h,
            utcOffsetSeconds = utcOffset,
            nowMillis = nowMillis,
            slotCount = WeatherEvaluator.EXTENDED_FORECAST_HOURS,
        )
        val prahaRolling = WeatherCache.sliceRollingForecast(
            allPoints = praha72h,
            utcOffsetSeconds = utcOffset,
            nowMillis = nowMillis,
            slotCount = WeatherEvaluator.EXTENDED_FORECAST_HOURS,
        )
        val evaluated = WeatherEvaluator.evaluateDual(
            primary = DefaultLocations.KOLIN,
            primaryPoints = kolinRolling,
            secondary = DefaultLocations.PRAGUE,
            secondaryPoints = prahaRolling,
        )

        val resolved = CommuteWindowResolver.resolveForCombination(
            combination = commuteRoute,
            nowMillis = nowMillis,
            utcOffsetSeconds = utcOffset,
            hours = evaluated,
        )

        assertFalse(resolved.isTomorrow)
        assertFalse(resolved.fellBackToAuto)
        assertEquals("08:00–18:00", resolved.displayLabel)
        assertEquals(2, resolved.startHourIndex) // 08:00 relative to 06:00
        assertEquals(12, resolved.endHourIndex)  // 18:00 relative to 06:00
        assertEquals("2026-12-16T08:00", evaluated[resolved.startHourIndex].isoTime)
        assertEquals("2026-12-16T18:00", evaluated[resolved.endHourIndex].isoTime)

        val range = WeatherEvaluator.evaluateRange(evaluated, resolved.startHourIndex, resolved.endHourIndex)!!
        assertEquals(OutfitTier.COOL, range.appearance.outfit)
        assertFalse(range.appearance.hasUmbrella)
        assertEquals("13:00", range.minTempHourLabel)
    }

    @Test
    fun commuteWindow_duringWindow_1000_evaluatesRemaining1000To1800WithoutDriftingTo2000() {
        val utcOffset = 3600 // UTC+1
        val nowMillis = localTimeMillis(2026, 12, 16, 10, 0, utcOffset)
        val commuteRoute = DefaultCombinations.WORK_COMMUTE.copy(
            isRecurringCommute = true,
            commuteStartHour = 8,
            commuteEndHour = 18,
        )

        // 08:00-09:00 (already passed) and 19:00-20:00 (would leak if window drifted +10h to 20:00!)
        // are freezing & rainy. Remaining window 10:00-18:00 is mild (16°C) and dry.
        val kolin72h = build72HourForecast { dayOffset, hour ->
            if (dayOffset == 0 && hour in 10..18) 16.0 to 10 else -4.0 to 90
        }
        val praha72h = build72HourForecast { dayOffset, hour ->
            if (dayOffset == 0 && hour in 10..18) 17.0 to 5 else -3.0 to 85
        }

        val kolinRolling = WeatherCache.sliceRollingForecast(
            allPoints = kolin72h,
            utcOffsetSeconds = utcOffset,
            nowMillis = nowMillis,
            slotCount = WeatherEvaluator.EXTENDED_FORECAST_HOURS,
        )
        val prahaRolling = WeatherCache.sliceRollingForecast(
            allPoints = praha72h,
            utcOffsetSeconds = utcOffset,
            nowMillis = nowMillis,
            slotCount = WeatherEvaluator.EXTENDED_FORECAST_HOURS,
        )
        val evaluated = WeatherEvaluator.evaluateDual(
            primary = DefaultLocations.KOLIN,
            primaryPoints = kolinRolling,
            secondary = DefaultLocations.PRAGUE,
            secondaryPoints = prahaRolling,
        )

        val resolved = CommuteWindowResolver.resolveForCombination(
            combination = commuteRoute,
            nowMillis = nowMillis,
            utcOffsetSeconds = utcOffset,
            hours = evaluated,
        )

        assertFalse(resolved.isTomorrow)
        assertFalse(resolved.fellBackToAuto)
        assertEquals("10:00–18:00", resolved.displayLabel)
        assertEquals(0, resolved.startHourIndex) // 10:00
        assertEquals(8, resolved.endHourIndex)   // 18:00 (NOT 10 / 20:00)
        assertEquals("2026-12-16T10:00", evaluated[resolved.startHourIndex].isoTime)
        assertEquals("2026-12-16T18:00", evaluated[resolved.endHourIndex].isoTime)

        val range = WeatherEvaluator.evaluateRange(evaluated, resolved.startHourIndex, resolved.endHourIndex)!!
        assertEquals(OutfitTier.MILD, range.appearance.outfit)
        assertFalse(range.appearance.hasUmbrella)

        // Confirm a naive drifting +10h window (10:00..20:00) WOULD have wrongly produced WINTER + Umbrella
        val driftingRange = WeatherEvaluator.evaluateRange(evaluated, 0, 10)!!
        assertEquals(OutfitTier.WINTER, driftingRange.appearance.outfit)
        assertTrue(driftingRange.appearance.hasUmbrella)
    }

    @Test
    fun commuteWindow_afterEnd_1900_rollsOverToTomorrow0800To1800AndSyncsWidgetAndBothDisplayModes() {
        val utcOffset = 3600 // UTC+1
        val nowMillis = localTimeMillis(2026, 12, 16, 19, 0, utcOffset)
        val commuteRoute = DefaultCombinations.WORK_COMMUTE.copy(
            isRecurringCommute = true,
            commuteStartHour = 8,
            commuteEndHour = 18,
        )

        // Tonight (19:00..07:00) is warm 26°C & dry; tomorrow 08:00-18:00 has 2°C + 80% rain at 11:00.
        val kolin72h = build72HourForecast { dayOffset, hour ->
            if (dayOffset == 1 && hour == 11) 2.0 to 20 else 26.0 to 5
        }
        val praha72h = build72HourForecast { dayOffset, hour ->
            if (dayOffset == 1 && hour == 11) 14.0 to 80 else 26.0 to 5
        }

        val kolinRolling = WeatherCache.sliceRollingForecast(
            allPoints = kolin72h,
            utcOffsetSeconds = utcOffset,
            nowMillis = nowMillis,
            slotCount = WeatherEvaluator.EXTENDED_FORECAST_HOURS,
        )
        val prahaRolling = WeatherCache.sliceRollingForecast(
            allPoints = praha72h,
            utcOffsetSeconds = utcOffset,
            nowMillis = nowMillis,
            slotCount = WeatherEvaluator.EXTENDED_FORECAST_HOURS,
        )
        val evaluated = WeatherEvaluator.evaluateDual(
            primary = DefaultLocations.KOLIN,
            primaryPoints = kolinRolling,
            secondary = DefaultLocations.PRAGUE,
            secondaryPoints = prahaRolling,
        )

        val resolved = CommuteWindowResolver.resolveForCombination(
            combination = commuteRoute,
            nowMillis = nowMillis,
            utcOffsetSeconds = utcOffset,
            hours = evaluated,
        )

        assertTrue(resolved.isTomorrow)
        assertFalse(resolved.fellBackToAuto)
        assertEquals("Tomorrow 08:00–18:00", resolved.displayLabel)
        assertEquals(13, resolved.startHourIndex) // Tomorrow 08:00 relative to 19:00
        assertEquals(23, resolved.endHourIndex)   // Tomorrow 18:00 relative to 19:00
        assertEquals("2026-12-17T08:00", evaluated[resolved.startHourIndex].isoTime)
        assertEquals("2026-12-17T18:00", evaluated[resolved.endHourIndex].isoTime)

        val widgetAppearance = WeatherEvaluator.appearanceForRange(
            hours = evaluated,
            startHour = resolved.startHourIndex,
            endHour = resolved.endHourIndex,
        )!!
        assertEquals(OutfitTier.WINTER, widgetAppearance.outfit)
        assertTrue(widgetAppearance.hasUmbrella)
        assertEquals(R.drawable.widget_winter_rain, OutfitMapper.widgetDrawableRes(widgetAppearance))

        val forecast = WeatherForecastResult(
            title = commuteRoute.displayTitle,
            subtitle = "Auto · Mon–Fri · ${resolved.displayLabel}",
            isDualCity = true,
            isAutoWeekdayActive = true,
            activeCombinationId = commuteRoute.id,
            hours = evaluated,
            fetchedAtMillis = nowMillis,
            utcOffsetSeconds = utcOffset,
            selectedStartHour = resolved.startHourIndex,
            selectedEndHour = resolved.endHourIndex,
            resolvedCommuteWindow = resolved,
        )

        // Both Detailed and Minimal modes match the exact resolved tomorrow commute window & widget
        val detailedUi = WeatherUiState(
            isLoading = false,
            forecast = forecast,
            selectedStartHour = resolved.startHourIndex,
            selectedEndHour = resolved.endHourIndex,
            isManualWindowOverride = false,
            displayMode = DisplayMode.DETAILED,
        )
        val minimalUi = detailedUi.copy(displayMode = DisplayMode.MINIMAL)

        assertTrue(detailedUi.isCommuteWindowActive)
        assertTrue(minimalUi.isCommuteWindowActive)
        assertEquals(13, minimalUi.effectiveStartHour)
        assertEquals(23, minimalUi.effectiveEndHour)
        assertEquals(widgetAppearance, detailedUi.targetAppearance)
        assertEquals(widgetAppearance, minimalUi.targetAppearance)

        // Temporary manual slider override in Minimal mode evaluates 0..3 (tonight: SUMMER, dry)
        val manualOverrideMinimal = minimalUi.copy(
            selectedStartHour = 0,
            selectedEndHour = 3,
            isManualWindowOverride = true,
        )
        assertFalse(manualOverrideMinimal.isCommuteWindowActive)
        assertEquals(0, manualOverrideMinimal.effectiveStartHour)
        assertEquals(3, manualOverrideMinimal.effectiveEndHour)
        assertEquals(OutfitTier.SUMMER, manualOverrideMinimal.targetAppearance.outfit)
        assertFalse(manualOverrideMinimal.targetAppearance.hasUmbrella)
    }

    @Test
    fun commuteWindow_nonRecurringAfterEnd_fallsBackToAutoModeCurrentHour() {
        val utcOffset = 3600
        val now1900 = localTimeMillis(2026, 12, 16, 19, 0, utcOffset)
        val points72h = build72HourForecast { _, _ -> 15.0 to 10 }
        val rolling = WeatherCache.sliceRollingForecast(
            allPoints = points72h,
            utcOffsetSeconds = utcOffset,
            nowMillis = now1900,
            slotCount = WeatherEvaluator.EXTENDED_FORECAST_HOURS,
        )

        val resolved = CommuteWindowResolver.resolveForPoints(
            isRecurringCommute = false,
            commuteStartHour = 8,
            commuteEndHour = 18,
            nowMillis = now1900,
            utcOffsetSeconds = utcOffset,
            points = rolling,
        )

        assertTrue(resolved.fellBackToAuto)
        assertFalse(resolved.isTomorrow)
        assertEquals(0, resolved.startHourIndex)
        assertEquals(0, resolved.endHourIndex)
        assertEquals("Now", resolved.displayLabel)

        // Also verify timestamp-based non-recurring manual window expiration helper
        val windowEndMillis = CommuteWindowResolver.parseIsoHourToEpochMillis(
            isoTime = "2026-12-16T18:00",
            utcOffsetSeconds = utcOffset,
        )!!
        assertFalse(
            CommuteWindowResolver.hasNonRecurringWindowEnded(
                windowEndEpochMillis = windowEndMillis,
                nowMillis = localTimeMillis(2026, 12, 16, 18, 0, utcOffset),
            ),
        )
        assertTrue(
            CommuteWindowResolver.hasNonRecurringWindowEnded(
                windowEndEpochMillis = windowEndMillis,
                nowMillis = localTimeMillis(2026, 12, 16, 18, 1, utcOffset),
            ),
        )
    }

    @Test
    fun cityCombination_jsonSerializationIsBackwardCompatibleAndPreservesCommuteWindow() {
        val legacyJson = """
            {
              "id": "legacy-route",
              "name": "Kolín + Praha",
              "primaryCity": {
                "id": "default-kolin",
                "name": "Kolín",
                "country": "Czechia",
                "latitude": 50.0281,
                "longitude": 15.2006
              },
              "secondaryCity": {
                "id": "default-prague",
                "name": "Praha",
                "country": "Czechia",
                "latitude": 50.0755,
                "longitude": 14.4378
              },
              "weekdays": [1, 2, 3, 4, 5]
            }
        """.trimIndent()

        val decodedLegacy = NetworkModule.json.decodeFromString<CityCombination>(legacyJson)
        assertFalse(decodedLegacy.isRecurringCommute)
        assertEquals(8, decodedLegacy.commuteStartHour)
        assertEquals(18, decodedLegacy.commuteEndHour)

        val recurring = decodedLegacy.copy(
            isRecurringCommute = true,
            commuteStartHour = 7,
            commuteEndHour = 17,
        )
        val encoded = NetworkModule.json.encodeToString(CityCombination.serializer(), recurring)
        val roundTripped = NetworkModule.json.decodeFromString<CityCombination>(encoded)
        assertTrue(roundTripped.isRecurringCommute)
        assertEquals(7, roundTripped.commuteStartHour)
        assertEquals(17, roundTripped.commuteEndHour)
        assertEquals("07:00–17:00", roundTripped.commuteWindowLabel)
    }

    @Test
    fun autoMode_evaluatesCurrentHourOnlyAcrossDetailedMinimalAndWidgetAndRestoresSavedWindowWhenOff() {
        // Hour 0 (Now): 23°C dry -> SUMMER, no umbrella
        // Hour 3 (+3h): 1°C + 85% rain -> WINTER + umbrella (must be ignored in Auto mode)
        val rawHours = List(WeatherEvaluator.FORECAST_HOURS) { idx ->
            val hh = String.format(Locale.US, "%02d", (12 + idx) % 24)
            val isStorm = idx == 3
            HourlyWeatherPoint(
                isoTime = "2026-12-16T$hh:00",
                hourLabel = "$hh:00",
                apparentTemperatureC = if (isStorm) 1.0 else 23.0,
                temperature2mC = if (isStorm) 2.0 else 23.0,
                precipitationProbability = if (isStorm) 85 else 5,
                precipitationMm = if (isStorm) 2.4 else 0.0,
                weatherCode = if (isStorm) 63 else 0,
            )
        }
        val evaluated = WeatherEvaluator.evaluateSingle(rawHours)
        val forecast = WeatherForecastResult(
            title = "Praha",
            subtitle = "Auto · Now",
            isDualCity = false,
            isAutoWeekdayActive = false,
            activeCombinationId = null,
            hours = evaluated,
            fetchedAtMillis = 0L,
            selectedStartHour = 0,
            selectedEndHour = 0,
            isAutoMode = true,
        )

        // Even if previous manual range was 0..10, Auto mode evaluates strictly hour 0..0
        val autoDetailed = WeatherUiState(
            isLoading = false,
            forecast = forecast,
            selectedStartHour = 0,
            selectedEndHour = 10,
            isAutoMode = true,
            displayMode = DisplayMode.DETAILED,
        )
        val autoMinimal = autoDetailed.copy(displayMode = DisplayMode.MINIMAL)
        val widgetAppearance = WeatherEvaluator.appearanceForRange(evaluated, 0, 0)!!

        assertEquals(0, autoDetailed.effectiveStartHour)
        assertEquals(0, autoDetailed.effectiveEndHour)
        assertEquals(0, autoMinimal.effectiveStartHour)
        assertEquals(0, autoMinimal.effectiveEndHour)
        assertFalse(autoDetailed.isCommuteWindowActive)
        assertEquals(OutfitTier.SUMMER, autoDetailed.targetAppearance.outfit)
        assertFalse(autoDetailed.targetAppearance.hasUmbrella)
        assertEquals(widgetAppearance, autoDetailed.targetAppearance)
        assertEquals(widgetAppearance, autoMinimal.targetAppearance)

        // Switching Auto off restores the 0..10 range immediately (catching the storm at +3h)
        val manualRestored = autoDetailed.copy(isAutoMode = false)
        assertEquals(0, manualRestored.effectiveStartHour)
        assertEquals(10, manualRestored.effectiveEndHour)
        assertEquals(OutfitTier.WINTER, manualRestored.targetAppearance.outfit)
        assertTrue(manualRestored.targetAppearance.hasUmbrella)
    }

    @Test
    fun autoLocationFallback_prefersLiveGpsThenLastKnownDeviceThenSavedCity() {
        val brnoGps = DefaultLocations.PRAGUE.copy(
            id = "device-auto-location",
            name = "Brno",
            latitude = 49.1951,
            longitude = 16.6068,
        )
        val basePrefs = AppPreferencesState(
            manualSelection = ActiveSelection.SingleLocation(DefaultLocations.KOLIN),
            autoWeekdayEnabled = false,
            savedCombinations = listOf(DefaultCombinations.WORK_COMMUTE),
            recentLocations = listOf(DefaultLocations.KOLIN),
            isAutoMode = true,
            lastKnownDeviceLocation = null,
        )

        // 1. Live GPS fix wins with no fallback notice
        val (liveLoc, liveNotice) = WeatherRepository.resolveAutoTargetLocation(
            prefs = basePrefs,
            locationResult = DeviceLocationResult.Success(brnoGps),
        )
        assertEquals("Brno", liveLoc.name)
        assertEquals(null, liveNotice)

        // 2. Missing permission with stored lastKnownDeviceLocation falls back to stored GPS coords
        val (cachedLoc, cachedNotice) = WeatherRepository.resolveAutoTargetLocation(
            prefs = basePrefs.copy(lastKnownDeviceLocation = brnoGps),
            locationResult = DeviceLocationResult.PermissionMissing("Location permission not granted"),
        )
        assertEquals("Brno", cachedLoc.name)
        assertTrue(cachedNotice!!.contains("last known", ignoreCase = true))

        // 3. Unavailable GPS with no stored GPS falls back to saved manual city
        val (savedLoc, savedNotice) = WeatherRepository.resolveAutoTargetLocation(
            prefs = basePrefs,
            locationResult = DeviceLocationResult.Unavailable("GPS unavailable"),
        )
        assertEquals("Kolín", savedLoc.name)
        assertTrue(savedNotice!!.contains("Kolín"))

        // 4. Dual-city manual selection falls back cleanly to primary city
        val dualPrefs = basePrefs.copy(
            manualSelection = ActiveSelection.DualCities(
                primary = DefaultLocations.KOLIN,
                secondary = DefaultLocations.PRAGUE,
                combinationId = DefaultCombinations.WORK_COMMUTE.id,
            ),
        )
        val (dualFallbackLoc, dualNotice) = WeatherRepository.resolveAutoTargetLocation(
            prefs = dualPrefs,
            locationResult = DeviceLocationResult.PermissionMissing("Denied"),
        )
        assertEquals("Kolín", dualFallbackLoc.name)
        assertTrue(dualNotice!!.contains("Kolín"))
    }

    @Test
    fun widgetBitmapTrimmer_trimsTransparentMarginsAndKeepsRegularAndUmbrellaPosesSafeAndLarge() {
        // 1. Verify tight opaque bounding box detection (ignoring transparent border & alpha <= 8 noise)
        val width = 100
        val height = 100
        val pixels = IntArray(width * height) { 0x00000000 }
        // Faint alpha noise (alpha = 4 <= threshold 8) in corner must be ignored
        pixels[2 * width + 3] = 0x04FFFFFF
        // Opaque character rectangle x=30..69 (width 40), y=15..84 (height 70)
        for (y in 15..84) {
            for (x in 30..69) {
                pixels[y * width + x] = 0xFF336699.toInt()
            }
        }
        val bounds = WidgetBitmapTrimmer.computeOpaqueContentBounds(pixels, width, height)!!
        assertEquals(30, bounds.left)
        assertEquals(15, bounds.top)
        assertEquals(70, bounds.right)
        assertEquals(85, bounds.bottom)
        assertEquals(40, bounds.width)
        assertEquals(70, bounds.height)

        // 2. Verify regular pose (winter beanie: 276x694 inside 1024x1024) fills >90% height & stays Binder-safe
        val regularSpec = WidgetBitmapTrimmer.computeScaledSpec(contentWidth = 276, contentHeight = 694)
        assertTrue(regularSpec.bitmapHeight <= WidgetBitmapTrimmer.MAX_OUTPUT_DIMENSION_PX)
        assertTrue(regularSpec.bitmapWidth * regularSpec.bitmapHeight <= WidgetBitmapTrimmer.MAX_OUTPUT_PIXELS)
        val regularContentFillH = (regularSpec.bitmapHeight - 2f * regularSpec.paddingPx) / regularSpec.bitmapHeight
        assertTrue("Expected regular pose to fill >90% height, got $regularContentFillH", regularContentFillH > 0.90f)
        assertTrue("Expected positive safe margin", regularSpec.paddingPx >= 1f)

        // 3. Verify umbrella pose (509x820 inside 1024x1024) fills >90% height & stays Binder-safe
        val umbrellaSpec = WidgetBitmapTrimmer.computeScaledSpec(contentWidth = 509, contentHeight = 820)
        assertTrue(umbrellaSpec.bitmapHeight <= WidgetBitmapTrimmer.MAX_OUTPUT_DIMENSION_PX)
        assertTrue(umbrellaSpec.bitmapWidth * umbrellaSpec.bitmapHeight <= WidgetBitmapTrimmer.MAX_OUTPUT_PIXELS)
        val umbrellaContentFillH = (umbrellaSpec.bitmapHeight - 2f * umbrellaSpec.paddingPx) / umbrellaSpec.bitmapHeight
        assertTrue("Expected umbrella pose to fill >90% height, got $umbrellaContentFillH", umbrellaContentFillH > 0.90f)
        assertTrue("Expected positive safe margin", umbrellaSpec.paddingPx >= 1f)
    }

    @Test
    fun lockedCameraFraming_remainsConsistentWithLockedLensAndRootScale() {
        val portraitDetailedDry = com.example.co_na_sebe_v2.ui.components.computeLockedCameraFraming(
            isLandscape = false,
            hasUmbrella = false,
            verticalPlacement = com.example.co_na_sebe_v2.ui.components.CharacterVerticalPlacement.STANDARD_DETAILED,
        )
        val portraitMinimalDry = com.example.co_na_sebe_v2.ui.components.computeLockedCameraFraming(
            isLandscape = false,
            hasUmbrella = false,
            verticalPlacement = com.example.co_na_sebe_v2.ui.components.CharacterVerticalPlacement.LOWERED_COMPACT,
        )
        val portraitAutoMinimalDry = com.example.co_na_sebe_v2.ui.components.computeLockedCameraFraming(
            isLandscape = false,
            hasUmbrella = false,
            verticalPlacement = com.example.co_na_sebe_v2.ui.components.CharacterVerticalPlacement.LOWERED_AUTO_MINIMAL,
        )
        val portraitDetailedRain = com.example.co_na_sebe_v2.ui.components.computeLockedCameraFraming(
            isLandscape = false,
            hasUmbrella = true,
            verticalPlacement = com.example.co_na_sebe_v2.ui.components.CharacterVerticalPlacement.STANDARD_DETAILED,
        )
        val portraitMinimalRain = com.example.co_na_sebe_v2.ui.components.computeLockedCameraFraming(
            isLandscape = false,
            hasUmbrella = true,
            verticalPlacement = com.example.co_na_sebe_v2.ui.components.CharacterVerticalPlacement.LOWERED_COMPACT,
        )
        val portraitAutoMinimalRain = com.example.co_na_sebe_v2.ui.components.computeLockedCameraFraming(
            isLandscape = false,
            hasUmbrella = true,
            verticalPlacement = com.example.co_na_sebe_v2.ui.components.CharacterVerticalPlacement.LOWERED_AUTO_MINIMAL,
        )
        val landscapeDry = com.example.co_na_sebe_v2.ui.components.computeLockedCameraFraming(
            isLandscape = true,
            hasUmbrella = false,
        )
        val landscapeRain = com.example.co_na_sebe_v2.ui.components.computeLockedCameraFraming(
            isLandscape = true,
            hasUmbrella = true,
        )

        listOf(
            portraitDetailedDry,
            portraitMinimalDry,
            portraitAutoMinimalDry,
            portraitDetailedRain,
            portraitMinimalRain,
            portraitAutoMinimalRain,
            landscapeDry,
            landscapeRain,
        ).forEach { framing ->
            assertEquals(
                com.example.co_na_sebe_v2.ui.components.LOCKED_CAMERA_FOCAL_LENGTH_MM,
                framing.focalLengthMm,
                0.001,
            )
            assertEquals(
                com.example.co_na_sebe_v2.ui.components.LOCKED_CHARACTER_ROOT_SCALE,
                framing.characterRootScale,
                0.001f,
            )
        }

        // Camera distance (scale) stays 100% locked across Detailed, Minimal, and Auto modes.
        assertEquals(portraitDetailedDry.z, portraitMinimalDry.z, 0.0001f)
        assertEquals(portraitDetailedDry.z, portraitAutoMinimalDry.z, 0.0001f)
        assertEquals(portraitDetailedRain.z, portraitMinimalRain.z, 0.0001f)
        assertEquals(portraitDetailedRain.z, portraitAutoMinimalRain.z, 0.0001f)

        // Higher camY/lookAtY lowers the character on screen in Minimal and Auto modes.
        assertTrue(portraitMinimalDry.camY > portraitDetailedDry.camY)
        assertTrue(portraitAutoMinimalDry.camY > portraitMinimalDry.camY)
        assertTrue(portraitMinimalRain.camY > portraitDetailedRain.camY)
        assertTrue(portraitAutoMinimalRain.camY > portraitMinimalRain.camY)

        // Umbrella framing pulls back slightly more than dry framing to prevent canopy clipping.
        assertTrue(portraitDetailedRain.z > portraitDetailedDry.z)
        assertTrue(landscapeRain.z > landscapeDry.z)
    }

    @Test
    fun layeredModel_mapsAllSixBaseThermalStatesFromApparentTemperature() {
        assertEquals(
            com.example.co_na_sebe_v2.domain.model.ThermalState.THERMAL_HOT,
            OutfitMapper.mapThermalState(25.0),
        )
        assertEquals(
            com.example.co_na_sebe_v2.domain.model.ThermalState.THERMAL_WARM,
            OutfitMapper.mapThermalState(24.9),
        )
        assertEquals(
            com.example.co_na_sebe_v2.domain.model.ThermalState.THERMAL_WARM,
            OutfitMapper.mapThermalState(18.0),
        )
        assertEquals(
            com.example.co_na_sebe_v2.domain.model.ThermalState.THERMAL_MILD,
            OutfitMapper.mapThermalState(17.9),
        )
        assertEquals(
            com.example.co_na_sebe_v2.domain.model.ThermalState.THERMAL_MILD,
            OutfitMapper.mapThermalState(12.0),
        )
        assertEquals(
            com.example.co_na_sebe_v2.domain.model.ThermalState.THERMAL_COOL,
            OutfitMapper.mapThermalState(11.9),
        )
        assertEquals(
            com.example.co_na_sebe_v2.domain.model.ThermalState.THERMAL_COOL,
            OutfitMapper.mapThermalState(5.0),
        )
        assertEquals(
            com.example.co_na_sebe_v2.domain.model.ThermalState.THERMAL_COLD,
            OutfitMapper.mapThermalState(4.9),
        )
        assertEquals(
            com.example.co_na_sebe_v2.domain.model.ThermalState.THERMAL_COLD,
            OutfitMapper.mapThermalState(4.0),
        )
        assertEquals(
            com.example.co_na_sebe_v2.domain.model.ThermalState.THERMAL_COLD,
            OutfitMapper.mapThermalState(0.0),
        )
        assertEquals(
            com.example.co_na_sebe_v2.domain.model.ThermalState.THERMAL_FREEZING,
            OutfitMapper.mapThermalState(-0.1),
        )
    }

    @Test
    fun layeredModel_coldWetPrecipitationForcesWaterproofInsulatedProtectionInsteadOfThinShell() {
        // code >= 51 && apparent_temperature <= 4°C must NEVER replace winter coat with thin rain shell
        val coldRain = OutfitMapper.evaluateRecommendation(
            apparentTemperatureC = 4.0,
            precipitationProbability = 75,
            precipitationMm = 1.4,
            weatherCode = 61,
        )
        assertEquals(com.example.co_na_sebe_v2.domain.model.ThermalState.THERMAL_COLD, coldRain.thermalState)
        assertEquals(com.example.co_na_sebe_v2.domain.model.OuterShellLayer.WATERPROOF_INSULATED_COAT, coldRain.outerShell)
        assertEquals(com.example.co_na_sebe_v2.domain.model.FootwearLayer.INSULATED_WATERPROOF_BOOTS, coldRain.footwear)
        assertEquals(OutfitTier.WINTER, coldRain.outfitTier)
        assertTrue(coldRain.hasUmbrella)
        assertTrue(com.example.co_na_sebe_v2.domain.model.AccessoryItem.UMBRELLA in coldRain.accessories)
        assertTrue(com.example.co_na_sebe_v2.domain.model.AccessoryItem.BEANIE in coldRain.accessories)
        assertEquals(R.drawable.widget_winter_rain, OutfitMapper.widgetDrawableRes(coldRain.appearance))

        // Freezing drizzle (56) at -2°C -> waterproof insulated coat + winter boots + umbrella
        val freezingDrizzle = OutfitMapper.evaluateRecommendation(
            apparentTemperatureC = -2.0,
            precipitationProbability = 50,
            precipitationMm = 0.5,
            weatherCode = 56,
        )
        assertEquals(com.example.co_na_sebe_v2.domain.model.ThermalState.THERMAL_FREEZING, freezingDrizzle.thermalState)
        assertEquals(com.example.co_na_sebe_v2.domain.model.OuterShellLayer.WATERPROOF_INSULATED_COAT, freezingDrizzle.outerShell)
        assertEquals(com.example.co_na_sebe_v2.domain.model.FootwearLayer.INSULATED_WATERPROOF_BOOTS, freezingDrizzle.footwear)
        assertEquals(OutfitTier.WINTER, freezingDrizzle.outfitTier)
        assertTrue(freezingDrizzle.hasUmbrella)
        assertTrue(com.example.co_na_sebe_v2.domain.model.AccessoryItem.GLOVES in freezingDrizzle.accessories)

        // Pure snow (73) at -3°C -> waterproof insulated coat + winter boots + winter accessories, NO umbrella
        val drySnow = OutfitMapper.evaluateRecommendation(
            apparentTemperatureC = -3.0,
            precipitationProbability = 70,
            precipitationMm = 1.8,
            weatherCode = 73,
        )
        assertEquals(com.example.co_na_sebe_v2.domain.model.OuterShellLayer.WATERPROOF_INSULATED_COAT, drySnow.outerShell)
        assertEquals(com.example.co_na_sebe_v2.domain.model.FootwearLayer.INSULATED_WATERPROOF_BOOTS, drySnow.footwear)
        assertEquals(OutfitTier.WINTER, drySnow.outfitTier)
        assertFalse(drySnow.hasUmbrella)
        assertEquals(R.drawable.widget_winter, OutfitMapper.widgetDrawableRes(drySnow.appearance))

        // Mild rain (63) at 15°C -> thin waterproof shell + waterproof boots + umbrella, preserves MILD tier
        val mildRain = OutfitMapper.evaluateRecommendation(
            apparentTemperatureC = 15.0,
            precipitationProbability = 80,
            precipitationMm = 3.0,
            weatherCode = 63,
        )
        assertEquals(com.example.co_na_sebe_v2.domain.model.ThermalState.THERMAL_MILD, mildRain.thermalState)
        assertEquals(com.example.co_na_sebe_v2.domain.model.OuterShellLayer.WATERPROOF_SHELL, mildRain.outerShell)
        assertEquals(com.example.co_na_sebe_v2.domain.model.FootwearLayer.WATERPROOF_BOOTS, mildRain.footwear)
        assertEquals(OutfitTier.MILD, mildRain.outfitTier)
        assertTrue(mildRain.hasUmbrella)
        assertEquals(R.drawable.widget_mild_rain, OutfitMapper.widgetDrawableRes(mildRain.appearance))
    }

    @Test
    fun layeredModel_wmoSeverityPriorityAndMixedSnowRainWindowConsistency() {
        assertTrue(OutfitMapper.weatherSeverityScore(99) > OutfitMapper.weatherSeverityScore(95))
        assertTrue(OutfitMapper.weatherSeverityScore(95) > OutfitMapper.weatherSeverityScore(67))
        assertTrue(OutfitMapper.weatherSeverityScore(67) > OutfitMapper.weatherSeverityScore(65))
        assertTrue(OutfitMapper.weatherSeverityScore(65) > OutfitMapper.weatherSeverityScore(75))
        assertTrue(OutfitMapper.weatherSeverityScore(75) > OutfitMapper.weatherSeverityScore(51))
        assertTrue(OutfitMapper.weatherSeverityScore(51) > OutfitMapper.weatherSeverityScore(45))
        assertTrue(OutfitMapper.weatherSeverityScore(45) > OutfitMapper.weatherSeverityScore(3))
        assertTrue(OutfitMapper.weatherSeverityScore(0) > OutfitMapper.weatherSeverityScore(null))
        assertTrue(OutfitMapper.weatherSeverityScore(0) > OutfitMapper.weatherSeverityScore(999))

        // Hour 0 has drizzle (51), Hour 1 has heavier snow (75) at 1°C ->
        // worstCode is 75, waterproof insulated coat is enforced, AND umbrella stays active from Hour 0.
        val points = listOf(
            HourlyWeatherPoint("2026-12-16T08:00", "08:00", 3.0, 4.0, 60, 0.6, 51),
            HourlyWeatherPoint("2026-12-16T09:00", "09:00", 1.0, 2.0, 80, 2.2, 75),
        )
        val evaluated = WeatherEvaluator.evaluateSingle(points)
        val range = WeatherEvaluator.evaluateRange(evaluated, 0, 1)!!
        assertEquals(75, range.worstWeatherCode)
        assertEquals(OutfitTier.WINTER, range.appearance.outfit)
        assertTrue(range.appearance.hasUmbrella)
        assertEquals(
            com.example.co_na_sebe_v2.domain.model.OuterShellLayer.WATERPROOF_INSULATED_COAT,
            range.recommendation?.outerShell,
        )
        // 3D character targetAppearance and widget appearance stay 100% consistent
        val widgetAppearance = WeatherEvaluator.appearanceForRange(evaluated, 0, 1)!!
        assertEquals(range.appearance, widgetAppearance)
        assertEquals(R.drawable.widget_winter_rain, OutfitMapper.widgetDrawableRes(widgetAppearance))
    }

    @Test
    fun layeredModel_missingOrUnknownWmoCodeFallsBackStrictlyToBaseThermalState() {
        val nullCode = OutfitMapper.evaluateRecommendation(
            apparentTemperatureC = 14.0,
            precipitationProbability = 75,
            precipitationMm = 2.0,
            weatherCode = null,
        )
        assertTrue(nullCode.isWmoFallback)
        assertEquals(com.example.co_na_sebe_v2.domain.model.ThermalState.THERMAL_MILD, nullCode.thermalState)
        assertEquals(com.example.co_na_sebe_v2.domain.model.WeatherOverlayType.NONE, nullCode.weatherOverlay)
        assertEquals(com.example.co_na_sebe_v2.domain.model.OuterShellLayer.LIGHT_LAYER, nullCode.outerShell)
        assertEquals(com.example.co_na_sebe_v2.domain.model.FootwearLayer.STANDARD, nullCode.footwear)
        assertTrue(nullCode.accessories.isEmpty())
        assertFalse(nullCode.hasUmbrella)
        assertEquals(OutfitTier.MILD, nullCode.outfitTier)
        assertEquals(null, OutfitMapper.weatherSummary(null))

        val unknownCode = OutfitMapper.evaluateRecommendation(
            apparentTemperatureC = -4.0,
            precipitationProbability = 90,
            precipitationMm = 3.0,
            weatherCode = 999,
        )
        assertTrue(unknownCode.isWmoFallback)
        assertEquals(com.example.co_na_sebe_v2.domain.model.ThermalState.THERMAL_FREEZING, unknownCode.thermalState)
        assertEquals(com.example.co_na_sebe_v2.domain.model.OuterShellLayer.INSULATED_COAT, unknownCode.outerShell)
        assertEquals(com.example.co_na_sebe_v2.domain.model.FootwearLayer.INSULATED_WATERPROOF_BOOTS, unknownCode.footwear)
        assertFalse(unknownCode.hasUmbrella)
        assertEquals(OutfitTier.WINTER, unknownCode.outfitTier)
        assertEquals(null, OutfitMapper.weatherSummary(999))

        // When one hour has a valid WMO code and another has null, the valid code wins in range evaluation.
        val mixedPoints = listOf(
            HourlyWeatherPoint("2026-12-16T08:00", "08:00", 15.0, 15.0, 0, 0.0, null),
            HourlyWeatherPoint("2026-12-16T09:00", "09:00", 15.0, 15.0, 70, 1.5, 61),
        )
        val evaluated = WeatherEvaluator.evaluateSingle(mixedPoints)
        val range = WeatherEvaluator.evaluateRange(evaluated, 0, 1)!!
        assertEquals(61, range.worstWeatherCode)
        assertFalse(range.recommendation?.isWmoFallback ?: true)
        assertTrue(range.appearance.hasUmbrella)
    }

    @Test
    fun offlineStaleCache_preservesCachedOutfitAndSurfacesSubtleStaleIndicator() {
        val points = listOf(
            HourlyWeatherPoint("2026-12-16T08:00", "08:00", 2.0, 3.0, 70, 1.2, 61),
        )
        val evaluated = WeatherEvaluator.evaluateSingle(points)
        val fetchedAt = 1_700_000_000_000L
        val nowMillis = fetchedAt + 2L * 60L * 60L * 1000L // 2 hours later

        val staleForecast = WeatherForecastResult(
            title = "Kolín",
            subtitle = "Central Bohemia, Czechia",
            isDualCity = false,
            isAutoWeekdayActive = false,
            activeCombinationId = null,
            hours = evaluated,
            fetchedAtMillis = fetchedAt,
            selectedStartHour = 0,
            selectedEndHour = 0,
            isStaleData = true,
        )
        val uiState = WeatherUiState(
            isLoading = false,
            forecast = staleForecast,
            selectedStartHour = 0,
            selectedEndHour = 0,
        )

        assertTrue(uiState.isStaleData)
        assertEquals(OutfitTier.WINTER, uiState.targetAppearance.outfit)
        assertTrue(uiState.targetAppearance.hasUmbrella)
        assertEquals(
            "Offline · Cached 2h ago",
            com.example.co_na_sebe_v2.ui.screen.formatStaleCacheLabel(fetchedAt, nowMillis),
        )
        assertEquals(
            "Offline · Cached forecast",
            com.example.co_na_sebe_v2.ui.screen.formatStaleCacheLabel(0L, nowMillis),
        )
    }

    @Test
    fun circularDial_mapsClockHoursClockwiseAndSnapsTouchPointsToWholeHours() {
        // 00/24 at top (-90°), 06 at right (0°), 12 at bottom (90°), 18 at left (180°)
        assertEquals(-90f, com.example.co_na_sebe_v2.ui.components.clockHourToAngleDegrees(0), 0.001f)
        assertEquals(-90f, com.example.co_na_sebe_v2.ui.components.clockHourToAngleDegrees(24), 0.001f)
        assertEquals(0f, com.example.co_na_sebe_v2.ui.components.clockHourToAngleDegrees(6), 0.001f)
        assertEquals(90f, com.example.co_na_sebe_v2.ui.components.clockHourToAngleDegrees(12), 0.001f)
        assertEquals(180f, com.example.co_na_sebe_v2.ui.components.clockHourToAngleDegrees(18), 0.001f)
        assertEquals(255f, com.example.co_na_sebe_v2.ui.components.clockHourToAngleDegrees(23), 0.001f)

        val center = androidx.compose.ui.geometry.Offset(100f, 100f)
        // Top -> 00
        assertEquals(0, com.example.co_na_sebe_v2.ui.components.touchPointToClockHour(androidx.compose.ui.geometry.Offset(100f, 20f), center))
        // Right -> 06
        assertEquals(6, com.example.co_na_sebe_v2.ui.components.touchPointToClockHour(androidx.compose.ui.geometry.Offset(180f, 100f), center))
        // Bottom -> 12
        assertEquals(12, com.example.co_na_sebe_v2.ui.components.touchPointToClockHour(androidx.compose.ui.geometry.Offset(100f, 180f), center))
        // Left -> 18
        assertEquals(18, com.example.co_na_sebe_v2.ui.components.touchPointToClockHour(androidx.compose.ui.geometry.Offset(20f, 100f), center))
        // Slightly left of top (around 345° clockwise) -> 23
        assertEquals(23, com.example.co_na_sebe_v2.ui.components.touchPointToClockHour(androidx.compose.ui.geometry.Offset(79f, 23f), center))
    }

    @Test
    fun circularDial_wrapsAcrossMidnightAtAnyTimeOfDayAndFormatsClean24HourLabels() {
        // Case 1: Now = 14:00 (48h forecast). Drag start to 23:00 and end to 06:00 -> 23:00 – 06:00, 7h.
        val hoursFrom14 = WeatherEvaluator.evaluateSingle(
            List(WeatherEvaluator.EXTENDED_FORECAST_HOURS) { idx ->
                val hh = String.format(Locale.US, "%02d", (14 + idx) % 24)
                val isOvernightStorm = idx in 9..16 // 23:00..06:00
                HourlyWeatherPoint(
                    isoTime = "2026-12-16T$hh:00",
                    hourLabel = "$hh:00",
                    apparentTemperatureC = if (isOvernightStorm) 2.0 else 16.0,
                    temperature2mC = if (isOvernightStorm) 3.0 else 17.0,
                    precipitationProbability = if (isOvernightStorm) 80 else 0,
                    precipitationMm = if (isOvernightStorm) 1.5 else 0.0,
                    weatherCode = if (isOvernightStorm) 61 else 1,
                )
            },
        )
        val (start1, midEnd1) = com.example.co_na_sebe_v2.ui.components.resolveClockThumbDrag(
            activeThumb = com.example.co_na_sebe_v2.ui.components.CircularThumb.START,
            targetClockHour = 23,
            nowClockHour = 14,
            currentStartIndex = 6, // 20:00
            currentEndIndex = 11,  // 01:00
            maxAvailableIndex = hoursFrom14.lastIndex,
        )
        assertEquals(9, start1)   // 23:00
        assertEquals(11, midEnd1) // 01:00 (2h)

        val (start2, end2) = com.example.co_na_sebe_v2.ui.components.resolveClockThumbDrag(
            activeThumb = com.example.co_na_sebe_v2.ui.components.CircularThumb.END,
            targetClockHour = 6,
            nowClockHour = 14,
            currentStartIndex = start1,
            currentEndIndex = midEnd1,
            maxAvailableIndex = hoursFrom14.lastIndex,
        )
        assertEquals(9, start2)  // 23:00
        assertEquals(16, end2)   // 06:00 tomorrow (7h)

        val labels = com.example.co_na_sebe_v2.ui.components.formatCircularDialLabels(hoursFrom14, start2, end2)
        assertEquals("23:00 – 06:00", labels.rangeText)
        assertEquals("7h", labels.durationText)
        assertFalse(labels.rangeText.contains("+"))
        assertFalse(labels.rangeText.contains("AM") || labels.rangeText.contains("PM"))

        // Evaluate forecast and widget identically for the midnight-wrapped range
        val range = WeatherEvaluator.evaluateRange(hoursFrom14, start2, end2)!!
        assertEquals(OutfitTier.WINTER, range.appearance.outfit)
        assertTrue(range.appearance.hasUmbrella)
        assertEquals(range.appearance, WeatherEvaluator.appearanceForRange(hoursFrom14, start2, end2))

        // Case 2: Early morning Now = 02:00 (48h forecast). Drag start across midnight to 23:00, keeping end at 06:00.
        val (earlyStart, earlyEnd) = com.example.co_na_sebe_v2.ui.components.resolveClockThumbDrag(
            activeThumb = com.example.co_na_sebe_v2.ui.components.CircularThumb.START,
            targetClockHour = 23,
            nowClockHour = 2,
            currentStartIndex = 0, // 02:00
            currentEndIndex = 4,   // 06:00
            maxAvailableIndex = WeatherEvaluator.MAX_MANUAL_SLOT_INDEX,
        )
        assertEquals(21, earlyStart) // 23:00 tonight
        assertEquals(28, earlyEnd)   // 06:00 tomorrow (7h span)
        assertEquals(7, earlyEnd - earlyStart)

        // Single-hour formatting at Now and at a future hour
        val nowLabels = com.example.co_na_sebe_v2.ui.components.formatCircularDialLabels(hoursFrom14, 0, 0)
        assertEquals("14:00", nowLabels.rangeText)
        assertEquals("Now", nowLabels.durationText)

        val singleFutureLabels = com.example.co_na_sebe_v2.ui.components.formatCircularDialLabels(hoursFrom14, 9, 9)
        assertEquals("23:00", singleFutureLabels.rangeText)
        assertEquals("1h", singleFutureLabels.durationText)
    }
}
