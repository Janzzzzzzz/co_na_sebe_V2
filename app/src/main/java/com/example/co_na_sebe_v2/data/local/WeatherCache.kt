package com.example.co_na_sebe_v2.data.local

import com.example.co_na_sebe_v2.domain.model.HourlyWeatherPoint
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Local hourly forecast cache (in-memory + DataStore persistence) with a 45-minute TTL.
 * Prevents excessive Open-Meteo requests while scrubbing the 1–24h slider or restarting the app.
 */
class WeatherCache(
    private val store: AppPreferencesStore,
    private val ttlMillis: Long = DEFAULT_TTL_MILLIS,
) {
    private val mutex = Mutex()
    private var loadedFromDisk = false
    private val memoryCache = mutableMapOf<String, CachedCityForecast>()

    suspend fun getFresh(
        cacheKey: String,
        nowMillis: Long = System.currentTimeMillis(),
    ): CachedCityForecast? = mutex.withLock {
        ensureLoadedLocked()
        val entry = memoryCache[cacheKey] ?: return null
        val age = nowMillis - entry.fetchedAtMillis
        return if (age in 0..ttlMillis) entry else null
    }

    suspend fun getStale(cacheKey: String): CachedCityForecast? = mutex.withLock {
        ensureLoadedLocked()
        return memoryCache[cacheKey]
    }

    suspend fun put(
        cacheKey: String,
        forecast: CachedCityForecast,
    ) = mutex.withLock {
        ensureLoadedLocked()
        memoryCache[cacheKey] = forecast
        store.writeForecastCache(memoryCache.toMap())
    }

    private suspend fun ensureLoadedLocked() {
        if (!loadedFromDisk) {
            memoryCache.putAll(store.readForecastCache())
            loadedFromDisk = true
        }
    }

    companion object {
        const val DEFAULT_TTL_MILLIS: Long = 45L * 60L * 1000L // 45 minutes

        /**
         * Slices a 48-hour forecast list to [slotCount] rolling hourly points starting at the
         * location's current local hour based on [utcOffsetSeconds].
         * Using 25 slots covers `0` (Now) through `24` (`+24h`) inclusive.
         */
        fun sliceRollingForecast(
            allPoints: List<HourlyWeatherPoint>,
            utcOffsetSeconds: Int,
            nowMillis: Long = System.currentTimeMillis(),
            slotCount: Int = 25,
        ): List<HourlyWeatherPoint> {
            if (allPoints.isEmpty()) return emptyList()
            val targetSize = slotCount.coerceAtLeast(1)
            val currentIsoHour = formatShiftedIsoHour(nowMillis, utcOffsetSeconds)
            val matchedIndex = allPoints.indexOfFirst { it.isoTime >= currentIsoHour }
            if (matchedIndex < 0) {
                return allPoints.takeLast(minOf(targetSize, allPoints.size))
            }
            val sliced = allPoints.drop(matchedIndex).take(targetSize)
            return if (sliced.isNotEmpty()) {
                sliced
            } else {
                allPoints.takeLast(minOf(targetSize, allPoints.size))
            }
        }

        /**
         * Slices a 48-hour forecast list to 24 rolling hours starting at the location's
         * current local hour based on [utcOffsetSeconds].
         */
        fun sliceRolling24Hours(
            allPoints: List<HourlyWeatherPoint>,
            utcOffsetSeconds: Int,
            nowMillis: Long = System.currentTimeMillis(),
        ): List<HourlyWeatherPoint> = sliceRollingForecast(
            allPoints = allPoints,
            utcOffsetSeconds = utcOffsetSeconds,
            nowMillis = nowMillis,
            slotCount = 24,
        )

        internal fun formatShiftedIsoHour(nowMillis: Long, utcOffsetSeconds: Int): String {
            val shiftedMillis = nowMillis + utcOffsetSeconds * 1000L
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                timeInMillis = shiftedMillis
            }
            val year = cal.get(Calendar.YEAR)
            val month = cal.get(Calendar.MONTH) + 1
            val day = cal.get(Calendar.DAY_OF_MONTH)
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            return String.format(Locale.US, "%04d-%02d-%02dT%02d:00", year, month, day, hour)
        }
    }
}
