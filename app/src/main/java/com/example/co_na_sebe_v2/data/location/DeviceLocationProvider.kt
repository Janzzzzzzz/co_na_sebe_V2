package com.example.co_na_sebe_v2.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.example.co_na_sebe_v2.domain.model.WeatherLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

sealed interface DeviceLocationResult {
    data class Success(val location: WeatherLocation) : DeviceLocationResult
    data class PermissionMissing(val message: String) : DeviceLocationResult
    data class Unavailable(val message: String) : DeviceLocationResult
}

interface DeviceLocationProvider {
    fun hasLocationPermission(): Boolean
    suspend fun fetchCurrentLocation(): DeviceLocationResult
}

/**
 * Resolves the device's current coordinates via Android's built-in [LocationManager] and
 * optionally reverse-geocodes the city name via [Geocoder]. Never crashes or hangs when
 * permissions are missing, GPS is disabled, or geocoding is offline.
 */
class AndroidDeviceLocationProvider(
    private val context: Context,
) : DeviceLocationProvider {

    override fun hasLocationPermission(): Boolean {
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return coarse || fine
    }

    @SuppressLint("MissingPermission")
    override suspend fun fetchCurrentLocation(): DeviceLocationResult = withContext(Dispatchers.IO) {
        if (!hasLocationPermission()) {
            return@withContext DeviceLocationResult.PermissionMissing(
                "Location permission not granted",
            )
        }

        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return@withContext DeviceLocationResult.Unavailable("Location service unavailable")

        val bestLastKnown = findBestLastKnownLocation(locationManager)
        val nowMillis = System.currentTimeMillis()
        val isFreshEnough = bestLastKnown != null &&
            (nowMillis - bestLastKnown.time) in 0..FRESH_LOCATION_MAX_AGE_MS

        val resolvedFix = if (isFreshEnough) {
            bestLastKnown
        } else {
            requestFreshSingleFix(locationManager) ?: bestLastKnown
        } ?: return@withContext DeviceLocationResult.Unavailable(
            "Unable to determine device location",
        )

        val geocoded = reverseGeocode(resolvedFix.latitude, resolvedFix.longitude)
        val weatherLocation = WeatherLocation(
            id = AUTO_LOCATION_ID,
            name = geocoded?.cityName?.takeIf { it.isNotBlank() } ?: FALLBACK_LOCATION_TITLE,
            country = geocoded?.country.orEmpty(),
            admin1 = geocoded?.admin1,
            latitude = resolvedFix.latitude,
            longitude = resolvedFix.longitude,
            timezone = null,
        )
        DeviceLocationResult.Success(weatherLocation)
    }

    @SuppressLint("MissingPermission")
    private fun findBestLastKnownLocation(locationManager: LocationManager): Location? {
        val candidates = candidateProviders(locationManager).mapNotNull { provider ->
            runCatching { locationManager.getLastKnownLocation(provider) }.getOrNull()
        }
        return candidates.maxWithOrNull(
            compareBy<Location> { it.time }.thenByDescending { it.accuracy },
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestFreshSingleFix(locationManager: LocationManager): Location? {
        val enabledProviders = candidateProviders(locationManager).filter { provider ->
            runCatching { locationManager.isProviderEnabled(provider) }.getOrDefault(false)
        }
        val preferredProvider = enabledProviders.firstOrNull() ?: return null

        return withTimeoutOrNull(CURRENT_LOCATION_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                val cancellationSignal = CancellationSignal()
                cont.invokeOnCancellation { cancellationSignal.cancel() }
                try {
                    LocationManagerCompat.getCurrentLocation(
                        locationManager,
                        preferredProvider,
                        cancellationSignal,
                        ContextCompat.getMainExecutor(context),
                    ) { location ->
                        if (cont.isActive) {
                            cont.resume(location)
                        }
                    }
                } catch (_: SecurityException) {
                    if (cont.isActive) cont.resume(null)
                } catch (_: Exception) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
    }

    private fun candidateProviders(locationManager: LocationManager): List<String> {
        val ordered = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ordered += LocationManager.FUSED_PROVIDER
        }
        ordered += LocationManager.NETWORK_PROVIDER
        ordered += LocationManager.GPS_PROVIDER
        ordered += LocationManager.PASSIVE_PROVIDER
        val available = runCatching { locationManager.allProviders }.getOrDefault(emptyList())
        return ordered.filter { it in available }
    }

    private data class ReverseGeocodeInfo(
        val cityName: String?,
        val admin1: String?,
        val country: String?,
    )

    private suspend fun reverseGeocode(
        latitude: Double,
        longitude: Double,
    ): ReverseGeocodeInfo? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.getDefault())
        return withTimeoutOrNull(GEOCODER_TIMEOUT_MS) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                suspendCancellableCoroutine { cont ->
                    try {
                        geocoder.getFromLocation(
                            latitude,
                            longitude,
                            1,
                            object : Geocoder.GeocodeListener {
                                override fun onGeocode(addresses: MutableList<Address>) {
                                    if (cont.isActive) {
                                        cont.resume(addresses.firstOrNull()?.toReverseGeocodeInfo())
                                    }
                                }

                                override fun onError(errorMessage: String?) {
                                    if (cont.isActive) cont.resume(null)
                                }
                            },
                        )
                    } catch (_: Exception) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                runCatching {
                    geocoder.getFromLocation(latitude, longitude, 1)
                        ?.firstOrNull()
                        ?.toReverseGeocodeInfo()
                }.getOrNull()
            }
        }
    }

    private fun Address.toReverseGeocodeInfo(): ReverseGeocodeInfo {
        val city = locality
            ?: subAdminArea
            ?: adminArea
            ?: featureName
        return ReverseGeocodeInfo(
            cityName = city,
            admin1 = adminArea,
            country = countryName,
        )
    }

    companion object {
        const val AUTO_LOCATION_ID = "device-auto-location"
        const val FALLBACK_LOCATION_TITLE = "Current location"
        private const val FRESH_LOCATION_MAX_AGE_MS = 15L * 60L * 1000L
        private const val CURRENT_LOCATION_TIMEOUT_MS = 4_500L
        private const val GEOCODER_TIMEOUT_MS = 2_500L
    }
}
