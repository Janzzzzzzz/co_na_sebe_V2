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
import com.example.co_na_sebe_v2.domain.model.HourlyWeatherPoint
import com.example.co_na_sebe_v2.domain.model.WeatherForecastResult
import com.example.co_na_sebe_v2.domain.model.WeatherLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class WeatherRepository(
    private val forecastApi: OpenMeteoForecastApi,
    private val geocodingApi: OpenMeteoGeocodingApi,
    private val preferencesStore: AppPreferencesStore,
    private val cache: WeatherCache,
) {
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
     * Resolves the active single city or weekday dual-city combination from DataStore,
     * evaluates hourly Open-Meteo data with identical worst-case & outfit rules,
     * and persists the current hour's evaluated appearance for instant widget rendering.
     */
    suspend fun loadActiveForecast(
        forceRefresh: Boolean = false,
        nowMillis: Long = System.currentTimeMillis(),
    ): WeatherForecastResult = withContext(Dispatchers.IO) {
        val prefs = preferencesStore.currentPreferences()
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
                    selectedHorizonHours = prefs.selectedHorizonHours,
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
                    selectedHorizonHours = prefs.selectedHorizonHours,
                )
            }
        }

        WeatherEvaluator.appearanceForHorizon(
            hours = result.hours,
            selectedHorizonHours = result.selectedHorizonHours,
        )?.let { horizonAppearance ->
            preferencesStore.saveLastWidgetAppearance(horizonAppearance)
        }
        result
    }

    suspend fun lastKnownWidgetAppearance(): CharacterAppearance? = withContext(Dispatchers.IO) {
        preferencesStore.readLastWidgetAppearance()
    }

    suspend fun setSelectedHorizonHours(horizonHours: Int) {
        preferencesStore.setSelectedHorizonHours(horizonHours)
    }

    suspend fun saveLastWidgetAppearance(appearance: CharacterAppearance) {
        preferencesStore.saveLastWidgetAppearance(appearance)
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
