package com.example.co_na_sebe_v2.data.repository

import com.example.co_na_sebe_v2.data.local.AppPreferencesState
import com.example.co_na_sebe_v2.data.local.AppPreferencesStore
import com.example.co_na_sebe_v2.data.local.CachedCityForecast
import com.example.co_na_sebe_v2.data.local.WeatherCache
import com.example.co_na_sebe_v2.data.location.DeviceLocationProvider
import com.example.co_na_sebe_v2.data.location.DeviceLocationResult
import com.example.co_na_sebe_v2.data.remote.ForecastResponseDto
import com.example.co_na_sebe_v2.data.remote.OpenMeteoForecastApi
import com.example.co_na_sebe_v2.data.remote.OpenMeteoGeocodingApi
import com.example.co_na_sebe_v2.domain.evaluator.CommuteWindowResolver
import com.example.co_na_sebe_v2.domain.evaluator.ResolvedTarget
import com.example.co_na_sebe_v2.domain.evaluator.WeatherEvaluator
import com.example.co_na_sebe_v2.domain.evaluator.WeekdayCombinationResolver
import com.example.co_na_sebe_v2.domain.model.ActiveSelection
import com.example.co_na_sebe_v2.domain.model.CharacterAppearance
import com.example.co_na_sebe_v2.domain.model.CityCombination
import com.example.co_na_sebe_v2.domain.model.DayOfWeekUtil
import com.example.co_na_sebe_v2.domain.model.DefaultLocations
import com.example.co_na_sebe_v2.domain.model.DisplayMode
import com.example.co_na_sebe_v2.domain.model.EvaluatedHourWeather
import com.example.co_na_sebe_v2.domain.model.HourlyWeatherPoint
import com.example.co_na_sebe_v2.domain.model.ResolvedCommuteWindow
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
    private val deviceLocationProvider: DeviceLocationProvider? = null,
) {
    private val horizonMutex = Mutex()

    val preferencesFlow: Flow<AppPreferencesState> = preferencesStore.preferencesFlow

    fun hasLocationPermission(): Boolean = deviceLocationProvider?.hasLocationPermission() == true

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
     *
     * Resolves the active single city or weekday dual-city combination AND:
     * - When the active route has `isRecurringCommute == true`: resolves the fixed daily window
     *   via [CommuteWindowResolver] against `nowMillis` (before start -> today's full window,
     *   during -> remaining `[now .. end]`, after end -> tomorrow's full window).
     * - When `isRecurringCommute == false` and a previous non-recurring window has already ended:
     *   automatically resets the expired window and falls back to Auto mode (current hour `0..0`).
     *
     * Evaluates hourly Open-Meteo data with identical range-bounded worst-case & outfit/umbrella
     * rules, and persists the resulting appearance for instant widget rendering.
     */
    suspend fun loadActiveForecast(
        forceRefresh: Boolean = false,
        nowMillis: Long = System.currentTimeMillis(),
        startHourOverride: Int? = null,
        endHourOverride: Int? = null,
    ): WeatherForecastResult = withContext(Dispatchers.IO) {
        var prefs = preferencesStore.currentPreferences()
        var resolved = WeekdayCombinationResolver.resolve(
            autoWeekdayEnabled = prefs.autoWeekdayEnabled,
            savedCombinations = prefs.savedCombinations,
            manualSelection = prefs.manualSelection,
            todayIsoWeekday = DayOfWeekUtil.todayIsoWeekday(nowMillis),
        )
        var activeCombination = findActiveCombination(resolved, prefs.savedCombinations)

        // Non-recurring window expiration -> automatically fall back to Auto mode (current location / current hour).
        val isRecurringRoute = activeCombination?.isRecurringCommute == true
        if (!prefs.isAutoMode &&
            !isRecurringRoute &&
            startHourOverride == null &&
            endHourOverride == null &&
            CommuteWindowResolver.hasNonRecurringWindowEnded(prefs.selectedWindowEndEpochMillis, nowMillis)
        ) {
            horizonMutex.withLock {
                preferencesStore.clearExpiredWindowAndEnableAuto()
            }
            prefs = preferencesStore.currentPreferences()
            resolved = WeekdayCombinationResolver.resolve(
                autoWeekdayEnabled = prefs.autoWeekdayEnabled,
                savedCombinations = prefs.savedCombinations,
                manualSelection = prefs.manualSelection,
                todayIsoWeekday = DayOfWeekUtil.todayIsoWeekday(nowMillis),
            )
            activeCombination = findActiveCombination(resolved, prefs.savedCombinations)
        }

        // Auto current-location mode: evaluate strictly current hour (0..0) for live GPS
        // coordinates with safe fallback to last known device coordinates or previously active city.
        if (prefs.isAutoMode) {
            val liveResult = deviceLocationProvider?.fetchCurrentLocation()
            if (liveResult is DeviceLocationResult.Success) {
                preferencesStore.saveLastKnownDeviceLocation(liveResult.location)
            }
            val (targetLocation, fallbackNotice) = resolveAutoTargetLocation(
                prefs = prefs,
                locationResult = liveResult,
            )
            val resolvedCity = fetchOrGetCachedCity(targetLocation, forceRefresh, nowMillis)
            val cached = resolvedCity.forecast
            val rolling = WeatherCache.sliceRollingForecast(
                allPoints = cached.points,
                utcOffsetSeconds = cached.utcOffsetSeconds,
                nowMillis = nowMillis,
                slotCount = WeatherEvaluator.EXTENDED_FORECAST_HOURS,
            )
            val evaluated = WeatherEvaluator.evaluateSingle(rolling)
            val autoResult = WeatherForecastResult(
                title = targetLocation.name,
                subtitle = if (fallbackNotice != null) "Auto · Fallback" else "Auto · Now",
                isDualCity = false,
                isAutoWeekdayActive = false,
                activeCombinationId = null,
                hours = evaluated,
                fetchedAtMillis = cached.fetchedAtMillis,
                utcOffsetSeconds = cached.utcOffsetSeconds,
                selectedStartHour = 0,
                selectedEndHour = 0,
                resolvedCommuteWindow = null,
                isAutoMode = true,
                autoLocationFallbackNotice = fallbackNotice,
                isStaleData = resolvedCity.isStale,
            )
            horizonMutex.withLock {
                WeatherEvaluator.appearanceForRange(
                    hours = autoResult.hours,
                    startHour = 0,
                    endHour = 0,
                )?.let { currentHourAppearance ->
                    preferencesStore.saveLastWidgetAppearance(currentHourAppearance)
                }
            }
            return@withContext autoResult
        }

        val effectiveRecurringRoute = activeCombination?.isRecurringCommute == true
        if (!effectiveRecurringRoute && startHourOverride != null && endHourOverride != null) {
            horizonMutex.withLock {
                preferencesStore.setSelectedHourRange(
                    startHour = startHourOverride,
                    endHour = endHourOverride,
                    windowEndEpochMillis = prefs.selectedWindowEndEpochMillis,
                )
            }
        }

        val maxManualEnd = if (prefs.displayMode == DisplayMode.MINIMAL) {
            WeatherEvaluator.MAX_HORIZON_HOUR
        } else {
            WeatherEvaluator.MAX_MANUAL_SLOT_INDEX
        }
        val rawManualStart = if (prefs.displayMode == DisplayMode.MINIMAL) {
            0
        } else {
            startHourOverride ?: prefs.selectedStartHour
        }
        val manualStart = rawManualStart.coerceIn(0, WeatherEvaluator.MAX_HORIZON_HOUR)
        val manualEnd = (endHourOverride ?: prefs.selectedEndHour)
            .coerceIn(manualStart, maxManualEnd)

        val result = when (val selection = resolved.selection) {
            is ActiveSelection.SingleLocation -> {
                val resolvedCity = fetchOrGetCachedCity(selection.location, forceRefresh, nowMillis)
                val cached = resolvedCity.forecast
                val rolling = WeatherCache.sliceRollingForecast(
                    allPoints = cached.points,
                    utcOffsetSeconds = cached.utcOffsetSeconds,
                    nowMillis = nowMillis,
                    slotCount = WeatherEvaluator.EXTENDED_FORECAST_HOURS,
                )
                val evaluated = WeatherEvaluator.evaluateSingle(rolling)
                val maxEndIndex = minOf(
                    maxManualEnd,
                    (evaluated.size - 1).coerceAtLeast(0),
                )
                val maxStartIndex = minOf(WeatherEvaluator.MAX_HORIZON_HOUR, maxEndIndex)
                val clampedStart = manualStart.coerceIn(0, maxStartIndex)
                val clampedEnd = manualEnd.coerceIn(clampedStart, maxEndIndex)
                WeatherForecastResult(
                    title = selection.location.name,
                    subtitle = selection.location.subtitle.takeIf { it.isNotBlank() },
                    isDualCity = false,
                    isAutoWeekdayActive = false,
                    activeCombinationId = null,
                    hours = evaluated,
                    fetchedAtMillis = cached.fetchedAtMillis,
                    utcOffsetSeconds = cached.utcOffsetSeconds,
                    selectedStartHour = clampedStart,
                    selectedEndHour = clampedEnd,
                    resolvedCommuteWindow = null,
                    isStaleData = resolvedCity.isStale,
                )
            }

            is ActiveSelection.DualCities -> {
                val (primaryResolved, secondaryResolved) = coroutineScope {
                    val primaryDeferred = async {
                        fetchOrGetCachedCity(selection.primary, forceRefresh, nowMillis)
                    }
                    val secondaryDeferred = async {
                        fetchOrGetCachedCity(selection.secondary, forceRefresh, nowMillis)
                    }
                    primaryDeferred.await() to secondaryDeferred.await()
                }
                val primaryCached = primaryResolved.forecast
                val secondaryCached = secondaryResolved.forecast

                val primaryRolling = WeatherCache.sliceRollingForecast(
                    allPoints = primaryCached.points,
                    utcOffsetSeconds = primaryCached.utcOffsetSeconds,
                    nowMillis = nowMillis,
                    slotCount = WeatherEvaluator.EXTENDED_FORECAST_HOURS,
                )
                val secondaryRolling = WeatherCache.sliceRollingForecast(
                    allPoints = secondaryCached.points,
                    utcOffsetSeconds = secondaryCached.utcOffsetSeconds,
                    nowMillis = nowMillis,
                    slotCount = WeatherEvaluator.EXTENDED_FORECAST_HOURS,
                )
                val evaluated = WeatherEvaluator.evaluateDual(
                    primary = selection.primary,
                    primaryPoints = primaryRolling,
                    secondary = selection.secondary,
                    secondaryPoints = secondaryRolling,
                )

                val resolvedCommute: ResolvedCommuteWindow? =
                    if (activeCombination != null && activeCombination.isRecurringCommute) {
                        CommuteWindowResolver.resolveForCombination(
                            combination = activeCombination,
                            nowMillis = nowMillis,
                            utcOffsetSeconds = primaryCached.utcOffsetSeconds,
                            hours = evaluated,
                        )
                    } else {
                        null
                    }

                val maxEndIndex = minOf(
                    maxManualEnd,
                    (evaluated.size - 1).coerceAtLeast(0),
                )
                val maxStartIndex = minOf(WeatherEvaluator.MAX_HORIZON_HOUR, maxEndIndex)
                val selectedStart: Int
                val selectedEnd: Int
                if (resolvedCommute != null && startHourOverride == null && endHourOverride == null) {
                    selectedStart = resolvedCommute.startHourIndex
                    selectedEnd = resolvedCommute.endHourIndex
                } else {
                    selectedStart = manualStart.coerceIn(0, maxStartIndex)
                    selectedEnd = manualEnd.coerceIn(selectedStart, maxEndIndex)
                }

                val subtitle = when {
                    resolvedCommute != null -> {
                        if (resolved.isAutoWeekdayActive && resolved.matchedCombination != null) {
                            "Auto · ${resolved.matchedCombination.scheduleSummary} · ${resolvedCommute.displayLabel}"
                        } else {
                            "Commute · ${resolvedCommute.displayLabel}"
                        }
                    }

                    resolved.isAutoWeekdayActive && resolved.matchedCombination != null -> {
                        "Auto · ${resolved.matchedCombination.scheduleSummary}"
                    }

                    else -> "Worst-case of both cities"
                }
                WeatherForecastResult(
                    title = selection.displayTitle,
                    subtitle = subtitle,
                    isDualCity = true,
                    isAutoWeekdayActive = resolved.isAutoWeekdayActive,
                    activeCombinationId = selection.combinationId,
                    hours = evaluated,
                    fetchedAtMillis = minOf(primaryCached.fetchedAtMillis, secondaryCached.fetchedAtMillis),
                    utcOffsetSeconds = primaryCached.utcOffsetSeconds,
                    selectedStartHour = selectedStart,
                    selectedEndHour = selectedEnd,
                    resolvedCommuteWindow = resolvedCommute,
                    isStaleData = primaryResolved.isStale || secondaryResolved.isStale,
                )
            }
        }

        // Persist the evaluated appearance for the latest active window atomically so a
        // concurrent slider adjustment is never overwritten by an older forecast load.
        horizonMutex.withLock {
            val maxIndex = (result.hours.size - 1).coerceAtLeast(0)
            val commute = result.resolvedCommuteWindow
            val (persistStart, persistEnd) = if (commute != null && commute.isRecurringCommute) {
                commute.startHourIndex.coerceIn(0, maxIndex) to
                    commute.endHourIndex.coerceIn(0, maxIndex)
            } else {
                val latestPrefs = preferencesStore.currentPreferences()
                val latestMaxEnd = if (latestPrefs.displayMode == DisplayMode.MINIMAL) {
                    minOf(WeatherEvaluator.MAX_HORIZON_HOUR, maxIndex)
                } else {
                    minOf(WeatherEvaluator.MAX_MANUAL_SLOT_INDEX, maxIndex)
                }
                val latestStart = if (latestPrefs.displayMode == DisplayMode.MINIMAL) {
                    0
                } else {
                    latestPrefs.selectedStartHour.coerceIn(0, minOf(WeatherEvaluator.MAX_HORIZON_HOUR, latestMaxEnd))
                }
                val latestEnd = latestPrefs.selectedEndHour.coerceIn(latestStart, latestMaxEnd)
                latestStart to latestEnd
            }
            WeatherEvaluator.appearanceForRange(
                hours = result.hours,
                startHour = persistStart,
                endHour = persistEnd,
            )?.let { rangeAppearance ->
                preferencesStore.saveLastWidgetAppearance(rangeAppearance)
            }
        }
        result
    }

    private fun findActiveCombination(
        resolved: ResolvedTarget,
        savedCombinations: List<CityCombination>,
    ): CityCombination? = when {
        resolved.matchedCombination != null -> resolved.matchedCombination
        resolved.selection is ActiveSelection.DualCities -> {
            val id = resolved.selection.combinationId
            if (id != null) savedCombinations.firstOrNull { it.id == id } else null
        }

        else -> null
    }

    suspend fun lastKnownWidgetAppearance(): CharacterAppearance? = withContext(Dispatchers.IO) {
        preferencesStore.readLastWidgetAppearance()
    }

    /**
     * Serializes persisting [startHour]..[endHour] and its evaluated [CharacterAppearance] in
     * DataStore so rapid slider scrubbing or background transitions never write out-of-order values.
     */
    suspend fun persistSelectedHourRange(
        startHour: Int,
        endHour: Int,
        evaluatedHours: List<EvaluatedHourWeather>? = null,
        utcOffsetSeconds: Int = 0,
    ): CharacterAppearance? = withContext(Dispatchers.IO) {
        horizonMutex.withLock {
            val clampedStart = startHour.coerceIn(0, WeatherEvaluator.MAX_HORIZON_HOUR)
            val clampedEnd = endHour.coerceIn(clampedStart, WeatherEvaluator.MAX_MANUAL_SLOT_INDEX)
            val windowEndEpochMillis = if (clampedEnd > 0) {
                evaluatedHours?.getOrNull(clampedEnd)?.isoTime?.let { iso ->
                    CommuteWindowResolver.parseIsoHourToEpochMillis(iso, utcOffsetSeconds)
                }
            } else {
                null
            }
            preferencesStore.setSelectedHourRange(
                startHour = clampedStart,
                endHour = clampedEnd,
                windowEndEpochMillis = windowEndEpochMillis,
            )
            val appearance = evaluatedHours?.let {
                WeatherEvaluator.appearanceForRange(
                    hours = it,
                    startHour = clampedStart,
                    endHour = clampedEnd,
                )
            }
            if (appearance != null) {
                preferencesStore.saveLastWidgetAppearance(appearance)
            }
            appearance
        }
    }

    private data class ResolvedCityForecast(
        val forecast: CachedCityForecast,
        val isStale: Boolean,
    )

    private suspend fun fetchOrGetCachedCity(
        location: WeatherLocation,
        forceRefresh: Boolean,
        nowMillis: Long,
    ): ResolvedCityForecast {
        val key = location.cacheKey
        if (!forceRefresh) {
            cache.getFresh(key, nowMillis)?.let {
                return ResolvedCityForecast(forecast = it, isStale = false)
            }
        }
        return try {
            val dto = forecastApi.getHourlyForecast(
                latitude = location.latitude,
                longitude = location.longitude,
            )
            val entry = dto.toCachedForecast(nowMillis)
            cache.put(key, entry)
            ResolvedCityForecast(forecast = entry, isStale = false)
        } catch (networkError: Exception) {
            // Gracefully serve stale local cache when offline or temporarily unreachable,
            // marking `isStale = true` so the UI surfaces a subtle offline indicator without
            // clearing the 3D character or last cached outfit.
            val stale = cache.getStale(key) ?: throw networkError
            ResolvedCityForecast(forecast = stale, isStale = true)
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

    suspend fun setAutoMode(enabled: Boolean) {
        preferencesStore.setAutoMode(enabled)
    }

    suspend fun setAutoWeekdayEnabled(enabled: Boolean) {
        preferencesStore.setAutoWeekdayEnabled(enabled)
    }

    suspend fun setDisplayMode(
        mode: DisplayMode,
        evaluatedHours: List<EvaluatedHourWeather>? = null,
        activeCommuteWindow: ResolvedCommuteWindow? = null,
    ): CharacterAppearance? = withContext(Dispatchers.IO) {
        horizonMutex.withLock {
            preferencesStore.setDisplayMode(mode)
            val appearance = evaluatedHours?.let { hours ->
                val maxIndex = (hours.size - 1).coerceAtLeast(0)
                val prefs = preferencesStore.currentPreferences()
                val (effectiveStart, effectiveEnd) = when {
                    prefs.isAutoMode -> 0 to 0
                    activeCommuteWindow != null && activeCommuteWindow.isRecurringCommute -> {
                        activeCommuteWindow.startHourIndex.coerceIn(0, maxIndex) to
                            activeCommuteWindow.endHourIndex.coerceIn(0, maxIndex)
                    }

                    else -> {
                        val maxEnd = if (mode == DisplayMode.MINIMAL) {
                            minOf(WeatherEvaluator.MAX_HORIZON_HOUR, maxIndex)
                        } else {
                            minOf(WeatherEvaluator.MAX_MANUAL_SLOT_INDEX, maxIndex)
                        }
                        val start = if (mode == DisplayMode.MINIMAL) {
                            0
                        } else {
                            prefs.selectedStartHour.coerceIn(0, minOf(WeatherEvaluator.MAX_HORIZON_HOUR, maxEnd))
                        }
                        val end = prefs.selectedEndHour.coerceIn(start, maxEnd)
                        start to end
                    }
                }
                WeatherEvaluator.appearanceForRange(
                    hours = hours,
                    startHour = effectiveStart,
                    endHour = effectiveEnd,
                )
            }
            if (appearance != null) {
                preferencesStore.saveLastWidgetAppearance(appearance)
            }
            appearance
        }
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
        // If auto-weekday mode already resolves to this combination for today, preserve weekday auto
        // while turning off Auto current-location mode.
        val alreadyActiveViaAuto = resolved.isAutoWeekdayActive &&
            resolved.matchedCombination?.id == combination.id
        if (alreadyActiveViaAuto) {
            if (prefs.isAutoMode) {
                preferencesStore.setAutoMode(false)
            }
        } else {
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

    companion object {
        /**
         * Resolves the location to query in Auto mode with graceful fallback:
         * 1. Live GPS/network fix from [DeviceLocationProvider]
         * 2. Last known device coordinates persisted in DataStore
         * 3. Previously active saved city (or default Prague)
         */
        fun resolveAutoTargetLocation(
            prefs: AppPreferencesState,
            locationResult: DeviceLocationResult?,
        ): Pair<WeatherLocation, String?> {
            if (locationResult is DeviceLocationResult.Success) {
                return locationResult.location to null
            }

            val cachedDevice = prefs.lastKnownDeviceLocation
            if (cachedDevice != null) {
                val notice = when (locationResult) {
                    is DeviceLocationResult.PermissionMissing ->
                        "Location permission off · Using last known location"
                    is DeviceLocationResult.Unavailable ->
                        "GPS unavailable · Using last known location"
                    is DeviceLocationResult.Success, null -> null
                }
                return cachedDevice to notice
            }

            val fallbackCity = when (val selection = prefs.manualSelection) {
                is ActiveSelection.SingleLocation -> selection.location
                is ActiveSelection.DualCities -> selection.primary
            }
            val safeFallback = fallbackCity.takeIf { it.name.isNotBlank() } ?: DefaultLocations.PRAGUE
            val notice = when (locationResult) {
                is DeviceLocationResult.PermissionMissing ->
                    "Location permission off · Showing ${safeFallback.name}"
                is DeviceLocationResult.Unavailable ->
                    "GPS unavailable · Showing ${safeFallback.name}"
                is DeviceLocationResult.Success, null -> "Using saved city · ${safeFallback.name}"
            }
            return safeFallback to notice
        }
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
            // Preserve null when Open-Meteo omits weather_code so OutfitMapper falls back
            // strictly to the temperature-based ThermalState rather than assuming Clear (0).
            val code: Int? = hourly.weatherCode.getOrNull(idx)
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
