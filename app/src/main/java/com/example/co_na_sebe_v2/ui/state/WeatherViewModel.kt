package com.example.co_na_sebe_v2.ui.state

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.co_na_sebe_v2.data.repository.WeatherRepository
import com.example.co_na_sebe_v2.domain.evaluator.WeatherEvaluator
import com.example.co_na_sebe_v2.domain.model.ActiveSelection
import com.example.co_na_sebe_v2.domain.model.CharacterAppearance
import com.example.co_na_sebe_v2.domain.model.CityCombination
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
    private var horizonDebounceJob: Job? = null
    private var hasInitializedHorizon = false
    private var lastLoadedLocationConfig: LocationConfigKey? = null

    private data class LocationConfigKey(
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
                val initialHorizon = if (!hasInitializedHorizon) {
                    hasInitializedHorizon = true
                    prefs.selectedHorizonHours
                } else {
                    _uiState.value.selectedHourIndex
                }

                _uiState.update { state ->
                    state.copy(
                        selectedHourIndex = initialHorizon,
                        autoWeekdayEnabled = prefs.autoWeekdayEnabled,
                        savedCombinations = prefs.savedCombinations,
                        recentLocations = prefs.recentLocations,
                    )
                }

                val configKey = LocationConfigKey(
                    manualSelection = prefs.manualSelection,
                    autoWeekdayEnabled = prefs.autoWeekdayEnabled,
                    savedCombinations = prefs.savedCombinations,
                )
                if (configKey != lastLoadedLocationConfig) {
                    lastLoadedLocationConfig = configKey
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
                )
            }
            try {
                val horizonOverride = if (hasInitializedHorizon) _uiState.value.selectedHourIndex else null
                val result = repository.loadActiveForecast(
                    forceRefresh = forceRefresh,
                    horizonOverride = horizonOverride,
                )
                val maxIndex = (result.hours.size - 1).coerceAtLeast(0)
                val activeHorizon = if (hasInitializedHorizon) {
                    _uiState.value.selectedHourIndex.coerceIn(0, maxIndex)
                } else {
                    hasInitializedHorizon = true
                    result.selectedHorizonHours.coerceIn(0, maxIndex)
                }
                _uiState.update { state ->
                    state.copy(
                        isLoading = false,
                        isRefreshing = false,
                        errorMessage = null,
                        forecast = result,
                        selectedHourIndex = activeHorizon,
                    )
                }
                // Immediately synchronize the home screen widget with the exact same
                // 0..selectedHorizonHours window evaluated in the app, then enqueue the worker.
                syncHorizonToWidgetAsync(
                    horizon = activeHorizon,
                    hours = result.hours,
                )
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
     * Updates the selected forecast horizon (0..23) purely from the locally cached forecast.
     * Never triggers network requests while scrubbing; persists & refreshes the widget once the
     * user finishes adjusting the slider (with a short 200ms fallback for non-drag adjustments).
     */
    fun selectHourIndex(index: Int) {
        val count = _uiState.value.forecast?.hours?.size ?: WeatherEvaluator.FORECAST_HOURS
        val clamped = index.coerceIn(0, (count - 1).coerceAtLeast(0))
        if (_uiState.value.selectedHourIndex != clamped) {
            hasInitializedHorizon = true
            _uiState.update { it.copy(selectedHourIndex = clamped) }
            scheduleDeferredHorizonCommit(clamped)
        }
    }

    /**
     * Called when the user finishes adjusting the 1–24h slider (or when the Activity stops).
     * Persists `selectedHorizonHours` in DataStore on [applicationScope] and immediately updates
     * the home screen widget + enqueues an immediate WorkManager refresh for `0..H`.
     */
    fun commitSelectedHourIndex() {
        horizonDebounceJob?.cancel()
        if (!hasInitializedHorizon) return
        val horizon = _uiState.value.selectedHourIndex
        syncHorizonToWidgetAsync(
            horizon = horizon,
            hours = _uiState.value.forecast?.hours,
        )
    }

    private fun scheduleDeferredHorizonCommit(horizon: Int) {
        horizonDebounceJob?.cancel()
        horizonDebounceJob = applicationScope.launch {
            delay(HORIZON_COMMIT_FALLBACK_MS)
            if (_uiState.value.selectedHourIndex == horizon) {
                persistAndPushHorizon(
                    horizon = horizon,
                    hours = _uiState.value.forecast?.hours,
                )
            }
        }
    }

    private fun syncHorizonToWidgetAsync(
        horizon: Int,
        hours: List<EvaluatedHourWeather>?,
    ) {
        applicationScope.launch {
            persistAndPushHorizon(horizon = horizon, hours = hours)
        }
    }

    private suspend fun persistAndPushHorizon(
        horizon: Int,
        hours: List<EvaluatedHourWeather>?,
    ) {
        val appearance = repository.persistSelectedHorizon(
            horizonHours = horizon,
            evaluatedHours = hours,
        )
        // Guard against stale writes: only push RemoteViews / enqueue worker if this horizon is
        // still the latest selected horizon in the app.
        if (_uiState.value.selectedHourIndex != horizon) return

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
            flushPendingHorizonIfInitialized()
            repository.selectSingleLocation(location)
            _uiState.update { it.copy(searchQuery = "", searchResults = emptyList()) }
            onWidgetRefreshRequested(false)
        }
    }

    fun selectCombination(combination: CityCombination) {
        applicationScope.launch {
            flushPendingHorizonIfInitialized()
            repository.selectDualCities(
                primary = combination.primaryCity,
                secondary = combination.secondaryCity,
                combinationId = combination.id,
                label = combination.displayTitle,
            )
            onWidgetRefreshRequested(false)
        }
    }

    fun setAutoWeekdayEnabled(enabled: Boolean) {
        applicationScope.launch {
            flushPendingHorizonIfInitialized()
            repository.setAutoWeekdayEnabled(enabled)
            onWidgetRefreshRequested(false)
        }
    }

    fun saveCombination(combination: CityCombination, activateImmediately: Boolean = false) {
        applicationScope.launch {
            flushPendingHorizonIfInitialized()
            repository.saveCombination(
                combination = combination,
                activateImmediately = activateImmediately,
            )
            onWidgetRefreshRequested(false)
        }
    }

    fun deleteCombination(combinationId: String) {
        applicationScope.launch {
            flushPendingHorizonIfInitialized()
            repository.deleteCombination(combinationId)
            onWidgetRefreshRequested(false)
        }
    }

    private suspend fun flushPendingHorizonIfInitialized() {
        horizonDebounceJob?.cancel()
        if (hasInitializedHorizon) {
            repository.persistSelectedHorizon(
                horizonHours = _uiState.value.selectedHourIndex,
                evaluatedHours = null,
            )
        }
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 300L
        private const val HORIZON_COMMIT_FALLBACK_MS = 200L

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
