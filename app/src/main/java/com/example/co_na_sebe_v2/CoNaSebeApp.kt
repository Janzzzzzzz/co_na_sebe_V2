package com.example.co_na_sebe_v2

import android.app.Application
import com.example.co_na_sebe_v2.data.local.AppPreferencesStore
import com.example.co_na_sebe_v2.data.local.WeatherCache
import com.example.co_na_sebe_v2.data.location.AndroidDeviceLocationProvider
import com.example.co_na_sebe_v2.data.location.DeviceLocationProvider
import com.example.co_na_sebe_v2.data.remote.NetworkModule
import com.example.co_na_sebe_v2.data.repository.WeatherRepository
import com.example.co_na_sebe_v2.widget.WeatherWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class CoNaSebeApp : Application() {

    /**
     * Application-scoped coroutine scope so DataStore horizon persistence and immediate
     * widget refreshes finish reliably even if the user immediately backgrounds the Activity.
     */
    val applicationScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    val preferencesStore: AppPreferencesStore by lazy {
        AppPreferencesStore(applicationContext)
    }

    val weatherCache: WeatherCache by lazy {
        WeatherCache(preferencesStore)
    }

    val deviceLocationProvider: DeviceLocationProvider by lazy {
        AndroidDeviceLocationProvider(applicationContext)
    }

    val repository: WeatherRepository by lazy {
        WeatherRepository(
            forecastApi = NetworkModule.forecastApi,
            geocodingApi = NetworkModule.geocodingApi,
            preferencesStore = preferencesStore,
            cache = weatherCache,
            deviceLocationProvider = deviceLocationProvider,
        )
    }

    override fun onCreate() {
        super.onCreate()
        WeatherWidgetUpdater.schedulePeriodicUpdates(this)
    }
}
