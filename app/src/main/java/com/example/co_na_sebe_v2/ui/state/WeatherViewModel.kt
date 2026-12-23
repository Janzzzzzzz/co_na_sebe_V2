package com.example.co_na_sebe_v2.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.co_na_sebe_v2.data.repository.WeatherRepository
import com.example.co_na_sebe_v2.domain.evaluator.WeatherEvaluator
import com.example.co_na_sebe_v2.domain.model.ActiveSelection
import com.example.co_na_sebe_v2.domain.model.CharacterAppearance
import com.example.co_na_sebe_v2.domain.model.CityCombination
import com.example.co_na_sebe_v2.domain.model.DisplayMode
import com.example.co_na_sebe_v2.domain.model.EvaluatedHourWeather
import com.example.co_na_sebe_v2.domain.model.WeatherLocation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class WeatherViewModel(
    private val repository: WeatherRepository,
    private val applicationScope: CoroutineScope,
    private val onAppearanceEvaluatedForWidget: (CharacterAppearance) -> Unit,
    private val onWidgetRefreshRequested: (forceRefresh: Boolean) -> Unit,
) : ViewModel() {

    private val _uiState = MutableStateFlow(WeatherUiState())
    val uiState: StateFlow<WeatherUiState> = _uiState.asStateFlow()

    private var loadJob: Job? = null
    private var searchJob: Job? = null
    private var rangeDebounceJob: Job? = null
    private var hasInitializedRange = false
    private var lastLoadedLocationConfig: LocationConfigKey? = null

    private data class LocationConfigKey(
        val isAutoMode: Boolean,
        val manualSelection: ActiveSelection,
        val autoWeekdayEnabled: Boolean,
        val savedCombinations: List<CityCombination>,
    )

    init {
        observePreferences()
    }

    private fun observePreferences() {
        viewModelScope.launch {
            repository.preferencesFlow.collectLatest { prefs ->
                val initialStart: Int
                val initialEnd: Int
                if (!hasInitializedRange) {
                    hasInitializedRange = true
                    initialStart = prefs.selectedStartHour
                    initialEnd = prefs.selectedEndHour.coerceAtLeast(initialStart)
                } else {
                    initialStart = _uiState.value.selectedStartHour
                    initialEnd = _uiState.value.selectedEndHour
                }

                _uiState.update { state ->
                    state.copy(
                        selectedStartHour = initialStart,
                        selectedEndHour = initialEnd,
                        isAutoMode = prefs.isAutoMode,
                        displayMode = prefs.displayMode,
                        autoWeekdayEnabled = prefs.autoWeekdayEnabled,
                        savedCombinations = prefs.savedCombinations,
                        recentLocations = prefs.recentLocations,
                    )
                }

                val configKey = LocationConfigKey(
                    isAutoMode = prefs.isAutoMode,
                    manualSelection = prefs.manualSelection,
                    autoWeekdayEnabled = prefs.autoWeekdayEnabled,
                    savedCombinations = prefs.savedCombinations,
                )
                if (configKey != lastLoadedLocationConfig) {
                    lastLoadedLocationConfig = configKey
                    _uiState.update { it.copy(isManualWindowOverride = false) }
                    loadForecast(forceRefresh = false)
                }
            }
        }
    }

    fun loadForecast(forceRefresh: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val hadData = _uiState.value.forecast != null
            _uiState.update {
                it.copy(
                    isLoading = !hadData,
                    isRefreshing = hadData && forceRefresh,
                    errorMessage = null,
                    isManualWindowOverride = if (forceRefresh) false else it.isManualWindowOverride,
                )
            }
            try {
                val stateSnapshot = _uiState.value
                val shouldPassManualOverride = hasInitializedRange &&
                    !stateSnapshot.isAutoMode &&
                    stateSnapshot.forecast?.resolvedCommuteWindow?.isRecurringCommute != true
                val startOverride = if (shouldPassManualOverride) stateSnapshot.effectiveStartHour else null
                val endOverride = if (shouldPassManualOverride) stateSnapshot.selectedEndHour else null
                val result = repository.loadActiveForecast(
                    forceRefresh = forceRefresh,
                    startHourOverride = startOverride,
                    endHourOverride = endOverride,
                )
                val maxIndex = (result.hours.size - 1).coerceAtLeast(0)
                val commuteWindow = result.resolvedCommuteWindow
                val activeStart: Int
                val activeEnd: Int
                if (result.isAutoMode) {
                    // Auto mode evaluates strictly current hour (0..0) while preserving saved manual range.
                    activeStart = _uiState.value.selectedStartHour.coerceIn(0, minOf(WeatherEvaluator.MAX_HORIZON_HOUR, maxIndex))
                    activeEnd = _uiState.value.selectedEndHour.coerceIn(activeStart, minOf(WeatherEvaluator.MAX_HORIZON_HOUR, maxIndex))
                } else if (commuteWindow != null && commuteWindow.isRecurringCommute && !stateSnapshot.isManualWindowOverride) {
                    hasInitializedRange = true
                    activeStart = commuteWindow.startHourIndex.coerceIn(0, maxIndex)
                    activeEnd = commuteWindow.endHourIndex.coerceIn(activeStart, maxIndex)
                } else if (hasInitializedRange && commuteWindow == null) {
                    val maxSliderIndex = minOf(WeatherEvaluator.MAX_HORIZON_HOUR, maxIndex)
                    activeStart = _uiState.value.selectedStartHour.coerceIn(0, maxSliderIndex)
                    activeEnd = _uiState.value.selectedEndHour.coerceIn(activeStart, maxSliderIndex)
                } else {
                    hasInitializedRange = true
                    activeStart = result.selectedStartHour.coerceIn(0, maxIndex)
                    activeEnd = result.selectedEndHour.coerceIn(activeStart, maxIndex)
                }
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = null,
                        forecast = result,
                        isAutoMode = result.isAutoMode,
                        autoLocationNotice = result.autoLocationFallbackNotice,
                        selectedStartHour = activeStart,
                        selectedEndHour = activeEnd,
                        isManualWindowOverride = false,
                    )
                }
                // Synchronize the home screen widget with the exact same active window evaluated
                // in the app (current hour 0..0 in Auto mode, commute window if recurring, or manual range).
                val updatedState = _uiState.value
                if (updatedState.isAutoMode || updatedState.isCommuteWindowActive) {
                    WeatherEvaluator.appearanceForRange(
                        hours = result.hours,
                        startHour = updatedState.effectiveStartHour,
                        endHour = updatedState.effectiveEndHour,
                    )?.let { onAppearanceEvaluatedForWidget(it) }
                    onWidgetRefreshRequested(false)
                } else {
                    syncRangeToWidgetAsync(
                        startHour = updatedState.effectiveStartHour,
                        endHour = updatedState.effectiveEndHour,
                        hours = result.hours,
                        utcOffsetSeconds = result.utcOffsetSeconds,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = e.localizedMessage?.takeIf { it.isNotBlank() }
                            ?: "Unable to fetch forecast. Check your internet connection.",
                    )
                }
            }
        }
    }

    /**
     * Updates the selected forecast range (`0 <= startHour <= endHour <= 24`) purely from the
     * locally cached forecast. Never triggers network requests while scrubbing; if a recurring
     * commute route is active, marks the adjustment as a temporary manual override so the user
     * can explore other hours and revert to the fixed commute window anytime.
     */
    fun selectHourRange(startHour: Int, endHour: Int) {
        val state = _uiState.value
        val maxAvailable = (state.forecast?.hours?.size?.minus(1) ?: WeatherEvaluator.MAX_MANUAL_SLOT_INDEX)
            .coerceAtLeast(0)
        val maxStartIndex = minOf(WeatherEvaluator.MAX_HORIZON_HOUR, maxAvailable)
        val maxEndIndex = if (state.displayMode == DisplayMode.MINIMAL) {
            minOf(WeatherEvaluator.MAX_HORIZON_HOUR, maxAvailable)
        } else {
            minOf(WeatherEvaluator.MAX_MANUAL_SLOT_INDEX, maxAvailable)
        }
        val clampedStart = if (state.displayMode == DisplayMode.MINIMAL) {
            0
        } else {
            startHour.coerceIn(0, maxStartIndex)
        }
        val clampedEnd = endHour.coerceIn(clampedStart, maxEndIndex)
        val hasRecurringCommute = state.resolvedCommuteWindow?.isRecurringCommute == true
        if (state.selectedStartHour != clampedStart ||
            state.selectedEndHour != clampedEnd ||
            (hasRecurringCommute && !state.isManualWindowOverride)
        ) {
            hasInitializedRange = true
            _uiState.update {
                it.copy(
                    selectedStartHour = clampedStart,
                    selectedEndHour = clampedEnd,
                    isManualWindowOverride = hasRecurringCommute,
                )
            }
            if (!hasRecurringCommute) {
                scheduleDeferredRangeCommit(clampedStart, clampedEnd)
            }
        }
    }

    /**
     * Clears any temporary manual slider override and snaps back to the active recurring
     * commute window (`08:00–18:00` today, remaining `now–18:00`, or `Tomorrow 08:00–18:00`).
     */
    fun resetToCommuteWindow() {
        val state = _uiState.value
        val commute = state.resolvedCommuteWindow ?: return
        val maxIndex = (state.forecast?.hours?.size?.minus(1) ?: commute.endHourIndex)
            .coerceAtLeast(0)
        _uiState.update {
            it.copy(
                selectedStartHour = commute.startHourIndex.coerceIn(0, maxIndex),
                selectedEndHour = commute.endHourIndex.coerceIn(0, maxIndex),
                isManualWindowOverride = false,
            )
        }
        state.forecast?.hours?.let { hours ->
            WeatherEvaluator.appearanceForRange(
                hours = hours,
                startHour = commute.startHourIndex,
                endHour = commute.endHourIndex,
            )?.let { onAppearanceEvaluatedForWidget(it) }
        }
        onWidgetRefreshRequested(false)
    }

    /**
     * Called when the user finishes adjusting the slider (or when the Activity stops).
     * Persists the active manual window in DataStore on [applicationScope] and immediately updates
     * the home screen widget + enqueues an immediate WorkManager refresh.
     */
    fun commitSelectedHourRange() {
        rangeDebounceJob?.cancel()
        if (!hasInitializedRange) return
        val state = _uiState.value
        if (state.isAutoMode || state.resolvedCommuteWindow?.isRecurringCommute == true) {
            // Auto mode and recurring commute routes are resolved directly by WeatherRepository.
            return
        }
        syncRangeToWidgetAsync(
            startHour = state.effectiveStartHour,
            endHour = state.effectiveEndHour,
            hours = state.forecast?.hours,
            utcOffsetSeconds = state.forecast?.utcOffsetSeconds ?: 0,
        )
    }

    private fun scheduleDeferredRangeCommit(startHour: Int, endHour: Int) {
        rangeDebounceJob?.cancel()
        rangeDebounceJob = applicationScope.launch {
            delay(RANGE_COMMIT_FALLBACK_MS)
            val current = _uiState.value
            if (current.resolvedCommuteWindow?.isRecurringCommute != true &&
                current.selectedStartHour == startHour &&
                current.selectedEndHour == endHour
            ) {
                persistAndPushRange(
                    startHour = startHour,
                    endHour = endHour,
                    hours = current.forecast?.hours,
                    utcOffsetSeconds = current.forecast?.utcOffsetSeconds ?: 0,
                )
            }
        }
    }

    private fun syncRangeToWidgetAsync(
        startHour: Int,
        endHour: Int,
        hours: List<EvaluatedHourWeather>?,
        utcOffsetSeconds: Int,
    ) {
        applicationScope.launch {
            persistAndPushRange(
                startHour = startHour,
                endHour = endHour,
                hours = hours,
                utcOffsetSeconds = utcOffsetSeconds,
            )
        }
    }

    private suspend fun persistAndPushRange(
        startHour: Int,
        endHour: Int,
        hours: List<EvaluatedHourWeather>?,
        utcOffsetSeconds: Int,
    ) {
        val appearance = repository.persistSelectedHourRange(
            startHour = startHour,
            endHour = endHour,
            evaluatedHours = hours,
            utcOffsetSeconds = utcOffsetSeconds,
        )
        // Guard against stale writes: only push RemoteViews / enqueue worker if this window is
        // still the latest active window in the app.
        val currentState = _uiState.value
        if (currentState.effectiveStartHour != startHour ||
            currentState.effectiveEndHour != endHour
        ) {
            return
        }

        if (appearance != null) {
            onAppearanceEvaluatedForWidget(appearance)
        }
        onWidgetRefreshRequested(false)
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query, searchError = null) }
        searchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _uiState.update { it.copy(searchResults = emptyList(), isSearching = false, searchError = null) }
            return
        }
        searchJob = viewModelScope.launch {
            _uiState.update { it.copy(isSearching = true, searchError = null) }
            delay(SEARCH_DEBOUNCE_MS)
            try {
                val results = repository.searchLocations(trimmed)
                _uiState.update {
                    it.copy(
                        searchResults = results,
                        isSearching = false,
                        searchError = if (results.isEmpty()) "No places found for \"$trimmed\"" else null,
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        searchError = "Search failed. Check your connection.",
                    )
                }
            }
        }
    }

    suspend fun searchLocationsOnce(query: String): List<WeatherLocation> {
        return runCatching { repository.searchLocations(query) }.getOrDefault(emptyList())
    }

    fun selectSingleLocation(location: WeatherLocation) {
        applicationScope.launch {
            flushPendingRangeIfInitialized()
            repository.selectSingleLocation(location)
            _uiState.update {
                it.copy(
                    searchQuery = "",
                    searchResults = emptyList(),
                    isAutoMode = false,
                    autoLocationNotice = null,
                    isManualWindowOverride = false,
                )
            }
            onWidgetRefreshRequested(false)
        }
    }

    fun selectCombination(combination: CityCombination) {
        applicationScope.launch {
            flushPendingRangeIfInitialized()
            repository.selectDualCities(
                primary = combination.primaryCity,
                secondary = combination.secondaryCity,
                combinationId = combination.id,
                label = combination.displayTitle,
            )
            _uiState.update {
                it.copy(
                    isAutoMode = false,
                    autoLocationNotice = null,
                    isManualWindowOverride = false,
                )
            }
            onWidgetRefreshRequested(false)
        }
    }

    fun hasLocationPermission(): Boolean = repository.hasLocationPermission()

    fun setAutoMode(enabled: Boolean) {
        applicationScope.launch {
            flushPendingRangeIfInitialized()
            repository.setAutoMode(enabled)
            _uiState.update {
                it.copy(
                    isAutoMode = enabled,
                    isManualWindowOverride = false,
                    autoLocationNotice = if (!enabled) null else it.autoLocationNotice,
                )
            }
            onWidgetRefreshRequested(false)
        }
    }

    fun onLocationPermissionResult(granted: Boolean) {
        if (_uiState.value.isAutoMode) {
            loadForecast(forceRefresh = granted)
        }
    }

    fun setAutoWeekdayEnabled(enabled: Boolean) {
        applicationScope.launch {
            flushPendingRangeIfInitialized()
            repository.setAutoWeekdayEnabled(enabled)
            _uiState.update {
                it.copy(
                    isManualWindowOverride = false,
                    isAutoMode = if (enabled) false else it.isAutoMode,
                    autoLocationNotice = if (enabled) null else it.autoLocationNotice,
                )
            }
            onWidgetRefreshRequested(false)
        }
    }

    fun setDisplayMode(mode: DisplayMode) {
        if (_uiState.value.displayMode == mode) return
        _uiState.update { it.copy(displayMode = mode) }
        val stateSnapshot = _uiState.value
        val currentHours = stateSnapshot.forecast?.hours
        val activeCommute = if (stateSnapshot.isCommuteWindowActive) {
            stateSnapshot.resolvedCommuteWindow
        } else {
            null
        }
        applicationScope.launch {
            flushPendingRangeIfInitialized()
            val appearance = repository.setDisplayMode(
                mode = mode,
                evaluatedHours = currentHours,
                activeCommuteWindow = activeCommute,
            )
            if (_uiState.value.displayMode == mode) {
                if (appearance != null) {
                    onAppearanceEvaluatedForWidget(appearance)
                }
                onWidgetRefreshRequested(false)
            }
        }
    }

    fun saveCombination(combination: CityCombination, activateImmediately: Boolean = false) {
        applicationScope.launch {
            flushPendingRangeIfInitialized()
            repository.saveCombination(
                combination = combination,
                activateImmediately = activateImmediately,
            )
            _uiState.update { it.copy(isManualWindowOverride = false) }
            onWidgetRefreshRequested(false)
        }
    }

    fun deleteCombination(combinationId: String) {
        applicationScope.launch {
            flushPendingRangeIfInitialized()
            repository.deleteCombination(combinationId)
            _uiState.update { it.copy(isManualWindowOverride = false) }
            onWidgetRefreshRequested(false)
        }
    }

    private suspend fun flushPendingRangeIfInitialized() {
        rangeDebounceJob?.cancel()
        val state = _uiState.value
        if (hasInitializedRange &&
            !state.isAutoMode &&
            state.resolvedCommuteWindow?.isRecurringCommute != true
        ) {
            repository.persistSelectedHourRange(
                startHour = state.selectedStartHour,
                endHour = state.selectedEndHour,
                evaluatedHours = state.forecast?.hours,
                utcOffsetSeconds = state.forecast?.utcOffsetSeconds ?: 0,
            )
        }
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 300L
        private const val RANGE_COMMIT_FALLBACK_MS = 200L

        fun factory(
            repository: WeatherRepository,
            applicationScope: CoroutineScope,
            onAppearanceEvaluatedForWidget: (CharacterAppearance) -> Unit,
            onWidgetRefreshRequested: (forceRefresh: Boolean) -> Unit,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return WeatherViewModel(
                    repository = repository,
                    applicationScope = applicationScope,
                    onAppearanceEvaluatedForWidget = onAppearanceEvaluatedForWidget,
                    onWidgetRefreshRequested = onWidgetRefreshRequested,
                ) as T
            }
        }
    }
}
