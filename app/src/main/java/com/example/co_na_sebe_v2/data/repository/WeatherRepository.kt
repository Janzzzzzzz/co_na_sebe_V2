package com.example.co_na_sebe_v2.data.repository

import com.example.co_na_sebe_v2.data.local.AppPreferencesState
import com.example.co_na_sebe_v2.data.local.AppPreferencesStore
import com.example.co_na_sebe_v2.data.local.CachedCityForecast
import com.example.co_na_sebe_v2.data.local.WeatherCache
import com.example.co_na_sebe_v2.data.remote.ForecastResponseDto
import com.example.co_na_sebe_v2.data.remote.OpenMeteoForecastApi
import com.example.co_na_sebe_v2.data.remote.OpenMeteoGeocodingApi
import com.example.co_na_sebe_v2.domain.evaluator.WeatherEvaluator
import com.example.co_na_sebe_v2.domain.evaluator.WeekdayCombinationResolver
import com.example.co_na_sebe_v2.domain.model.ActiveSelection
import com.example.co_na_sebe_v2.domain.model.CharacterAppearance
import com.example.co_na_sebe_v2.domain.model.CityCombination
import com.example.co_na_sebe_v2.domain.model.DayOfWeekUtil
import com.example.co_na_sebe_v2.domain.model.EvaluatedHourWeather
import com.example.co_na_sebe_v2.domain.model.HourlyWeatherPoint
import com.example.co_na_sebe_v2.domain.model.WeatherForecastResult
import com.example.co_na_sebe_v2.domain.model.WeatherLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class WeatherRepository(
    private val forecastApi: OpenMeteoForecastApi,
    private val geocodingApi: OpenMeteoGeocodingApi,
    private val preferencesStore: AppPreferencesStore,
    private val cache: WeatherCache,
) {
    private val horizonMutex = Mutex()

    val preferencesFlow: Flow<AppPreferencesState> = preferencesStore.preferencesFlow

    suspend fun searchLocations(query: String): List<WeatherLocation> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return@withContext emptyList()
        val response = geocodingApi.searchLocations(query = trimmed)
        response.results.orEmpty().map { dto ->
            WeatherLocation(
                id = "om-${dto.id}",
                name = dto.name,
                country = dto.country.orEmpty(),
                admin1 = dto.admin1,
                latitude = dto.latitude,
                longitude = dto.longitude,
                timezone = dto.timezone,
            )
        }
    }

    /**
     * Single source of truth used by both the main app and the home screen widget.
     * Resolves the active single city or weekday dual-city combination AND `selectedHorizonHours`
     * from DataStore, evaluates hourly Open-Meteo data with identical `0..H` worst-case &
     * outfit/umbrella rules, and persists the resulting horizon appearance for instant widget
     * rendering.
     */
    suspend fun loadActiveForecast(
        forceRefresh: Boolean = false,
        nowMillis: Long = System.currentTimeMillis(),
        horizonOverride: Int? = null,
    ): WeatherForecastResult = withContext(Dispatchers.IO) {
        if (horizonOverride != null) {
            horizonMutex.withLock {
                preferencesStore.setSelectedHorizonHours(horizonOverride)
            }
        }
        val prefs = preferencesStore.currentPreferences()
        val effectiveHorizon = (horizonOverride ?: prefs.selectedHorizonHours)
            .coerceIn(0, WeatherEvaluator.FORECAST_HOURS - 1)
        val resolved = WeekdayCombinationResolver.resolve(
            autoWeekdayEnabled = prefs.autoWeekdayEnabled,
            savedCombinations = prefs.savedCombinations,
            manualSelection = prefs.manualSelection,
            todayIsoWeekday = DayOfWeekUtil.todayIsoWeekday(nowMillis),
        )

        val result = when (val selection = resolved.selection) {
            is ActiveSelection.SingleLocation -> {
                val cached = fetchOrGetCachedCity(selection.location, forceRefresh, nowMillis)
                val rolling = WeatherCache.sliceRolling24Hours(
                    allPoints = cached.points,
                    utcOffsetSeconds = cached.utcOffsetSeconds,
                    nowMillis = nowMillis,
                )
                val evaluated = WeatherEvaluator.evaluateSingle(rolling)
                WeatherForecastResult(
                    title = selection.location.name,
                    subtitle = selection.location.subtitle.takeIf { it.isNotBlank() },
                    isDualCity = false,
                    isAutoWeekdayActive = false,
                    activeCombinationId = null,
                    hours = evaluated,
                    fetchedAtMillis = cached.fetchedAtMillis,
                    selectedHorizonHours = effectiveHorizon,
                )
            }

            is ActiveSelection.DualCities -> {
                val (primaryCached, secondaryCached) = coroutineScope {
                    val primaryDeferred = async {
                        fetchOrGetCachedCity(selection.primary, forceRefresh, nowMillis)
                    }
                    val secondaryDeferred = async {
                        fetchOrGetCachedCity(selection.secondary, forceRefresh, nowMillis)
                    }
                    primaryDeferred.await() to secondaryDeferred.await()
                }

                val primaryRolling = WeatherCache.sliceRolling24Hours(
                    allPoints = primaryCached.points,
                    utcOffsetSeconds = primaryCached.utcOffsetSeconds,
                    nowMillis = nowMillis,
                )
                val secondaryRolling = WeatherCache.sliceRolling24Hours(
                    allPoints = secondaryCached.points,
                    utcOffsetSeconds = secondaryCached.utcOffsetSeconds,
                    nowMillis = nowMillis,
                )
                val evaluated = WeatherEvaluator.evaluateDual(
                    primary = selection.primary,
                    primaryPoints = primaryRolling,
                    secondary = selection.secondary,
                    secondaryPoints = secondaryRolling,
                )
                val subtitle = if (resolved.isAutoWeekdayActive && resolved.matchedCombination != null) {
                    "Auto · ${resolved.matchedCombination.scheduleSummary}"
                } else {
                    "Worst-case of both cities"
                }
                WeatherForecastResult(
                    title = selection.displayTitle,
                    subtitle = subtitle,
                    isDualCity = true,
                    isAutoWeekdayActive = resolved.isAutoWeekdayActive,
                    activeCombinationId = selection.combinationId,
                    hours = evaluated,
                    fetchedAtMillis = minOf(primaryCached.fetchedAtMillis, secondaryCached.fetchedAtMillis),
                    selectedHorizonHours = effectiveHorizon,
                )
            }
        }

        // Persist the evaluated appearance for the latest selected horizon atomically so a
        // concurrent slider adjustment is never overwritten by an older forecast load.
        horizonMutex.withLock {
            val latestHorizon = preferencesStore.currentPreferences().selectedHorizonHours
                .coerceIn(0, (result.hours.size - 1).coerceAtLeast(0))
            WeatherEvaluator.appearanceForHorizon(
                hours = result.hours,
                selectedHorizonHours = latestHorizon,
            )?.let { horizonAppearance ->
                preferencesStore.saveLastWidgetAppearance(horizonAppearance)
            }
        }
        result
    }

    suspend fun lastKnownWidgetAppearance(): CharacterAppearance? = withContext(Dispatchers.IO) {
        preferencesStore.readLastWidgetAppearance()
    }

    /**
     * Serializes persisting [horizonHours] and its evaluated [CharacterAppearance] in DataStore
     * so rapid slider scrubbing or background transitions never write out-of-order values.
     */
    suspend fun persistSelectedHorizon(
        horizonHours: Int,
        evaluatedHours: List<EvaluatedHourWeather>? = null,
    ): CharacterAppearance? = withContext(Dispatchers.IO) {
        horizonMutex.withLock {
            val clamped = horizonHours.coerceIn(0, WeatherEvaluator.FORECAST_HOURS - 1)
            preferencesStore.setSelectedHorizonHours(clamped)
            val appearance = evaluatedHours?.let {
                WeatherEvaluator.appearanceForHorizon(it, clamped)
            }
            if (appearance != null) {
                preferencesStore.saveLastWidgetAppearance(appearance)
            }
            appearance
        }
    }

    private suspend fun fetchOrGetCachedCity(
        location: WeatherLocation,
        forceRefresh: Boolean,
        nowMillis: Long,
    ): CachedCityForecast {
        val key = location.cacheKey
        if (!forceRefresh) {
            cache.getFresh(key, nowMillis)?.let { return it }
        }
        return try {
            val dto = forecastApi.getHourlyForecast(
                latitude = location.latitude,
                longitude = location.longitude,
            )
            val entry = dto.toCachedForecast(nowMillis)
            cache.put(key, entry)
            entry
        } catch (networkError: Exception) {
            // Gracefully serve stale local cache when offline or temporarily unreachable
            cache.getStale(key) ?: throw networkError
        }
    }

    suspend fun selectSingleLocation(location: WeatherLocation) {
        preferencesStore.setManualSelection(
            selection = ActiveSelection.SingleLocation(location),
            disableAutoWeekday = true,
        )
    }

    suspend fun selectDualCities(
        primary: WeatherLocation,
        secondary: WeatherLocation,
        combinationId: String? = null,
        label: String? = null,
    ) {
        preferencesStore.setManualSelection(
            selection = ActiveSelection.DualCities(
                primary = primary,
                secondary = secondary,
                combinationId = combinationId,
                label = label,
            ),
            disableAutoWeekday = true,
        )
    }

    suspend fun setAutoWeekdayEnabled(enabled: Boolean) {
        preferencesStore.setAutoWeekdayEnabled(enabled)
    }

    suspend fun saveCombination(
        combination: CityCombination,
        activateImmediately: Boolean = false,
        todayIsoWeekday: Int = DayOfWeekUtil.todayIsoWeekday(),
    ) {
        preferencesStore.upsertCombination(combination)
        if (!activateImmediately) return

        val prefs = preferencesStore.currentPreferences()
        val resolved = WeekdayCombinationResolver.resolve(
            autoWeekdayEnabled = prefs.autoWeekdayEnabled,
            savedCombinations = prefs.savedCombinations,
            manualSelection = prefs.manualSelection,
            todayIsoWeekday = todayIsoWeekday,
        )
        // If auto-weekday mode already resolves to this combination for today, preserve auto mode.
        val alreadyActiveViaAuto = resolved.isAutoWeekdayActive &&
            resolved.matchedCombination?.id == combination.id
        if (!alreadyActiveViaAuto) {
            selectDualCities(
                primary = combination.primaryCity,
                secondary = combination.secondaryCity,
                combinationId = combination.id,
                label = combination.displayTitle,
            )
        }
    }

    suspend fun deleteCombination(combinationId: String) {
        preferencesStore.deleteCombination(combinationId)
    }

    private fun ForecastResponseDto.toCachedForecast(fetchedAtMillis: Long): CachedCityForecast {
        val times = hourly.time
        val points = times.indices.map { idx ->
            val iso = times[idx]
            val hourLabel = iso.substringAfter('T', iso).take(5)
            val temp2m = hourly.temperature2m.getOrNull(idx) ?: 15.0
            val apparent = hourly.apparentTemperature.getOrNull(idx) ?: temp2m
            val precipProb = hourly.precipitationProbability.getOrNull(idx) ?: 0
            val precipMm = hourly.precipitation.getOrNull(idx) ?: 0.0
            val code = hourly.weatherCode.getOrNull(idx) ?: 0
            HourlyWeatherPoint(
                isoTime = iso,
                hourLabel = hourLabel,
                apparentTemperatureC = apparent,
                temperature2mC = temp2m,
                precipitationProbability = precipProb,
                precipitationMm = precipMm,
                weatherCode = code,
            )
        }
        return CachedCityForecast(
            fetchedAtMillis = fetchedAtMillis,
            utcOffsetSeconds = utcOffsetSeconds,
            points = points,
        )
    }
}
