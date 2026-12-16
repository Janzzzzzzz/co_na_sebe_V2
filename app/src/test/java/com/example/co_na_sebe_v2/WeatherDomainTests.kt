package com.example.co_na_sebe_v2

import com.example.co_na_sebe_v2.data.local.WeatherCache
import com.example.co_na_sebe_v2.domain.evaluator.OutfitMapper
import com.example.co_na_sebe_v2.domain.evaluator.WeatherEvaluator
import com.example.co_na_sebe_v2.domain.evaluator.WeekdayCombinationResolver
import com.example.co_na_sebe_v2.domain.model.ActiveSelection
import com.example.co_na_sebe_v2.domain.model.DayOfWeekUtil
import com.example.co_na_sebe_v2.domain.model.DefaultCombinations
import com.example.co_na_sebe_v2.domain.model.DefaultLocations
import com.example.co_na_sebe_v2.domain.model.HourlyWeatherPoint
import com.example.co_na_sebe_v2.domain.model.OutfitTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherDomainTests {

    @Test
    fun outfitMapper_mapsApparentTemperatureTiersCorrectly() {
        assertEquals(OutfitTier.SUMMER, OutfitMapper.mapOutfit(25.0))
        assertEquals(OutfitTier.SUMMER, OutfitMapper.mapOutfit(21.0))
        assertEquals(OutfitTier.MILD, OutfitMapper.mapOutfit(18.5))
        assertEquals(OutfitTier.MILD, OutfitMapper.mapOutfit(14.0))
        assertEquals(OutfitTier.COOL, OutfitMapper.mapOutfit(10.0))
        assertEquals(OutfitTier.COOL, OutfitMapper.mapOutfit(5.0))
        assertEquals(OutfitTier.WINTER, OutfitMapper.mapOutfit(4.9))
        assertEquals(OutfitTier.WINTER, OutfitMapper.mapOutfit(-6.0))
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

        // App UI state at selectedHourIndex = 10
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
                selectedHorizonHours = horizonHours,
            ),
            selectedHourIndex = horizonHours,
        )

        // Widget evaluation reading the persisted selectedHorizonHours = 10
        val widgetAppearance = WeatherEvaluator.appearanceForHorizon(
            hours = evaluated,
            selectedHorizonHours = horizonHours,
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

        val hour0Appearance = WeatherEvaluator.appearanceForHorizon(evaluated, 0)!!
        assertEquals(OutfitTier.COOL, hour0Appearance.outfit)
        assertEquals(R.drawable.widget_cool, OutfitMapper.widgetDrawableRes(hour0Appearance))

        val horizon4Appearance = WeatherEvaluator.appearanceForHorizon(evaluated, 4)!!
        assertEquals(OutfitTier.WINTER, horizon4Appearance.outfit)
        assertEquals(R.drawable.widget_winter, OutfitMapper.widgetDrawableRes(horizon4Appearance))
    }
}
