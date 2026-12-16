package com.example.co_na_sebe_v2.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.co_na_sebe_v2.data.remote.NetworkModule
import com.example.co_na_sebe_v2.domain.evaluator.WeatherEvaluator
import com.example.co_na_sebe_v2.domain.model.ActiveSelection
import com.example.co_na_sebe_v2.domain.model.CharacterAppearance
import com.example.co_na_sebe_v2.domain.model.CityCombination
import com.example.co_na_sebe_v2.domain.model.DefaultCombinations
import com.example.co_na_sebe_v2.domain.model.DefaultLocations
import com.example.co_na_sebe_v2.domain.model.HourlyWeatherPoint
import com.example.co_na_sebe_v2.domain.model.OutfitTier
import com.example.co_na_sebe_v2.domain.model.WeatherLocation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private val Context.appDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "co_na_sebe_preferences",
)

@Serializable
data class CachedCityForecast(
    val fetchedAtMillis: Long,
    val utcOffsetSeconds: Int,
    val points: List<HourlyWeatherPoint>,
)

data class AppPreferencesState(
    val manualSelection: ActiveSelection,
    val autoWeekdayEnabled: Boolean,
    val savedCombinations: List<CityCombination>,
    val recentLocations: List<WeatherLocation>,
    val selectedHorizonHours: Int = 0,
)

class AppPreferencesStore(
    private val context: Context,
    private val json: Json = NetworkModule.json,
) {
    private object Keys {
        val ACTIVE_SELECTION = stringPreferencesKey("active_selection_json")
        val AUTO_WEEKDAY_ENABLED = booleanPreferencesKey("auto_weekday_enabled")
        val SAVED_COMBINATIONS = stringPreferencesKey("saved_combinations_json")
        val RECENT_LOCATIONS = stringPreferencesKey("recent_locations_json")
        val SELECTED_HORIZON_HOURS = intPreferencesKey("selected_horizon_hours")
        val FORECAST_CACHE = stringPreferencesKey("forecast_cache_json")
        val LAST_WIDGET_OUTFIT = stringPreferencesKey("last_widget_outfit")
        val LAST_WIDGET_UMBRELLA = booleanPreferencesKey("last_widget_umbrella")
    }

    /**
     * Emits only when active location selection, auto-weekday setting, saved combinations,
     * or recent locations actually change (ignoring cache / widget appearance writes).
     */
    val preferencesFlow: Flow<AppPreferencesState> = context.appDataStore.data
        .map { prefs -> parsePreferences(prefs) }
        .distinctUntilChanged()

    suspend fun currentPreferences(): AppPreferencesState {
        return parsePreferences(context.appDataStore.data.first())
    }

    private fun parsePreferences(prefs: Preferences): AppPreferencesState {
        val manualSelection = prefs[Keys.ACTIVE_SELECTION]?.let { raw ->
            runCatching { json.decodeFromString<ActiveSelection>(raw) }.getOrNull()
        } ?: ActiveSelection.SingleLocation(DefaultLocations.PRAGUE)

        val autoWeekday = prefs[Keys.AUTO_WEEKDAY_ENABLED] ?: true

        val combinations = if (prefs.contains(Keys.SAVED_COMBINATIONS)) {
            prefs[Keys.SAVED_COMBINATIONS]?.let { raw ->
                runCatching { json.decodeFromString<List<CityCombination>>(raw) }.getOrNull()
            } ?: emptyList()
        } else {
            listOf(DefaultCombinations.WORK_COMMUTE)
        }

        val recent = prefs[Keys.RECENT_LOCATIONS]?.let { raw ->
            runCatching { json.decodeFromString<List<WeatherLocation>>(raw) }.getOrNull()
        } ?: listOf(DefaultLocations.PRAGUE, DefaultLocations.KOLIN)

        val selectedHorizonHours = (prefs[Keys.SELECTED_HORIZON_HOURS] ?: 0)
            .coerceIn(0, WeatherEvaluator.FORECAST_HOURS - 1)

        return AppPreferencesState(
            manualSelection = manualSelection,
            autoWeekdayEnabled = autoWeekday,
            savedCombinations = combinations,
            recentLocations = recent,
            selectedHorizonHours = selectedHorizonHours,
        )
    }

    suspend fun setManualSelection(
        selection: ActiveSelection,
        disableAutoWeekday: Boolean = true,
    ) {
        context.appDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_SELECTION] = json.encodeToString(ActiveSelection.serializer(), selection)
            if (disableAutoWeekday) {
                prefs[Keys.AUTO_WEEKDAY_ENABLED] = false
            }
            val locationsToAdd = when (selection) {
                is ActiveSelection.SingleLocation -> listOf(selection.location)
                is ActiveSelection.DualCities -> listOf(selection.primary, selection.secondary)
            }
            val existing = prefs[Keys.RECENT_LOCATIONS]?.let { raw ->
                runCatching { json.decodeFromString<List<WeatherLocation>>(raw) }.getOrNull()
            } ?: listOf(DefaultLocations.PRAGUE, DefaultLocations.KOLIN)
            val merged = (locationsToAdd + existing)
                .distinctBy { it.cacheKey }
                .take(MAX_RECENT_LOCATIONS)
            prefs[Keys.RECENT_LOCATIONS] = json.encodeToString(merged)
        }
    }

    suspend fun setAutoWeekdayEnabled(enabled: Boolean) {
        context.appDataStore.edit { prefs ->
            prefs[Keys.AUTO_WEEKDAY_ENABLED] = enabled
        }
    }

    suspend fun setSelectedHorizonHours(horizonHours: Int) {
        val clamped = horizonHours.coerceIn(0, WeatherEvaluator.FORECAST_HOURS - 1)
        context.appDataStore.edit { prefs ->
            prefs[Keys.SELECTED_HORIZON_HOURS] = clamped
        }
    }

    suspend fun upsertCombination(combination: CityCombination) {
        context.appDataStore.edit { prefs ->
            val state = parsePreferences(prefs)
            val current = state.savedCombinations.toMutableList()
            val index = current.indexOfFirst { it.id == combination.id }
            if (index >= 0) {
                current[index] = combination
            } else {
                current.add(0, combination)
            }
            prefs[Keys.SAVED_COMBINATIONS] = json.encodeToString(current)

            // Keep manual selection synchronized if it references the edited combination.
            val manual = state.manualSelection
            if (manual is ActiveSelection.DualCities && manual.combinationId == combination.id) {
                prefs[Keys.ACTIVE_SELECTION] = json.encodeToString(
                    ActiveSelection.serializer(),
                    ActiveSelection.DualCities(
                        primary = combination.primaryCity,
                        secondary = combination.secondaryCity,
                        combinationId = combination.id,
                        label = combination.displayTitle,
                    ),
                )
            }
        }
    }

    suspend fun deleteCombination(combinationId: String) {
        context.appDataStore.edit { prefs ->
            val state = parsePreferences(prefs)
            val updated = state.savedCombinations.filterNot { it.id == combinationId }
            prefs[Keys.SAVED_COMBINATIONS] = json.encodeToString(updated)

            val manual = state.manualSelection
            if (manual is ActiveSelection.DualCities && manual.combinationId == combinationId) {
                prefs[Keys.ACTIVE_SELECTION] = json.encodeToString(
                    ActiveSelection.serializer(),
                    ActiveSelection.SingleLocation(manual.primary),
                )
            }
        }
    }

    suspend fun saveLastWidgetAppearance(appearance: CharacterAppearance) {
        context.appDataStore.edit { prefs ->
            prefs[Keys.LAST_WIDGET_OUTFIT] = appearance.outfit.name
            prefs[Keys.LAST_WIDGET_UMBRELLA] = appearance.hasUmbrella
        }
    }

    suspend fun readLastWidgetAppearance(): CharacterAppearance? {
        val prefs = context.appDataStore.data.first()
        val outfitName = prefs[Keys.LAST_WIDGET_OUTFIT] ?: return null
        val outfit = OutfitTier.entries.firstOrNull { it.name == outfitName } ?: return null
        val hasUmbrella = prefs[Keys.LAST_WIDGET_UMBRELLA] ?: false
        return CharacterAppearance(outfit = outfit, hasUmbrella = hasUmbrella)
    }

    suspend fun readForecastCache(): Map<String, CachedCityForecast> {
        val raw = context.appDataStore.data.first()[Keys.FORECAST_CACHE] ?: return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, CachedCityForecast>>(raw)
        }.getOrDefault(emptyMap())
    }

    suspend fun writeForecastCache(cache: Map<String, CachedCityForecast>) {
        val trimmed = cache.entries
            .sortedByDescending { it.value.fetchedAtMillis }
            .take(MAX_CACHED_LOCATIONS)
            .associate { it.key to it.value }
        context.appDataStore.edit { prefs ->
            prefs[Keys.FORECAST_CACHE] = json.encodeToString(trimmed)
        }
    }

    companion object {
        private const val MAX_RECENT_LOCATIONS = 8
        private const val MAX_CACHED_LOCATIONS = 16
    }
}
