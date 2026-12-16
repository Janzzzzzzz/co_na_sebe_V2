package com.example.co_na_sebe_v2

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.co_na_sebe_v2.ui.screen.WeatherScreen
import com.example.co_na_sebe_v2.ui.state.WeatherViewModel
import com.example.co_na_sebe_v2.ui.theme.Co_na_sebe_V2Theme
import com.example.co_na_sebe_v2.widget.WeatherWidgetUpdater

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val app = application as CoNaSebeApp

        setContent {
            Co_na_sebe_V2Theme {
                val weatherViewModel: WeatherViewModel = viewModel(
                    factory = WeatherViewModel.factory(
                        repository = app.repository,
                        applicationScope = app.applicationScope,
                        onAppearanceEvaluatedForWidget = { appearance ->
                            WeatherWidgetUpdater.updateWidgetsWithAppearance(
                                context = applicationContext,
                                appearance = appearance,
                            )
                        },
                        onWidgetRefreshRequested = { forceRefresh ->
                            WeatherWidgetUpdater.enqueueImmediateRefresh(
                                context = applicationContext,
                                forceRefresh = forceRefresh,
                            )
                        },
                    ),
                )
                val uiState by weatherViewModel.uiState.collectAsStateWithLifecycle()

                // Guarantee any in-flight slider horizon adjustment is flushed to DataStore and
                // synced to the home screen widget when the user navigates to the home screen.
                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner, weatherViewModel) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_STOP) {
                            weatherViewModel.commitSelectedHourIndex()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                WeatherScreen(
                    uiState = uiState,
                    onSelectHourIndex = weatherViewModel::selectHourIndex,
                    onHourSelectionFinished = weatherViewModel::commitSelectedHourIndex,
                    onRefresh = { weatherViewModel.loadForecast(forceRefresh = true) },
                    onSearchQueryChange = weatherViewModel::updateSearchQuery,
                    onSelectSingleLocation = weatherViewModel::selectSingleLocation,
                    onSelectCombination = weatherViewModel::selectCombination,
                    onToggleAutoWeekday = weatherViewModel::setAutoWeekdayEnabled,
                    onSaveCombination = weatherViewModel::saveCombination,
                    onDeleteCombination = weatherViewModel::deleteCombination,
                    onSearchLocationsOnce = weatherViewModel::searchLocationsOnce,
                )
            }
        }
    }
}
