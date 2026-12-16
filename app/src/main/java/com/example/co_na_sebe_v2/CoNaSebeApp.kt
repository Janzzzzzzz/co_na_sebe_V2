package com.example.co_na_sebe_v2

import android.app.Application
import com.example.co_na_sebe_v2.data.local.AppPreferencesStore
import com.example.co_na_sebe_v2.data.local.WeatherCache
import com.example.co_na_sebe_v2.data.remote.NetworkModule
import com.example.co_na_sebe_v2.data.repository.WeatherRepository
import com.example.co_na_sebe_v2.widget.WeatherWidgetUpdater

class CoNaSebeApp : Application() {

    val preferencesStore: AppPreferencesStore by lazy {
        AppPreferencesStore(applicationContext)
    }

    val weatherCache: WeatherCache by lazy {
        WeatherCache(preferencesStore)
    }

    val repository: WeatherRepository by lazy {
        WeatherRepository(
            forecastApi = NetworkModule.forecastApi,
            geocodingApi = NetworkModule.geocodingApi,
            preferencesStore = preferencesStore,
            cache = weatherCache,
        )
    }

    override fun onCreate() {
        super.onCreate()
        WeatherWidgetUpdater.schedulePeriodicUpdates(this)
    }
}
