package com.example.co_na_sebe_v2.domain.model

import kotlinx.serialization.Serializable
import java.util.Locale

@Serializable
data class WeatherLocation(
    val id: String,
    val name: String,
    val country: String,
    val admin1: String? = null,
    val latitude: Double,
    val longitude: Double,
    val timezone: String? = null,
) {
    val cacheKey: String
        get() = String.format(Locale.US, "%.3f,%.3f", latitude, longitude)

    val subtitle: String
        get() = listOfNotNull(admin1?.takeIf { it.isNotBlank() && !it.equals(name, ignoreCase = true) }, country.takeIf { it.isNotBlank() })
            .joinToString(", ")
}

object DefaultLocations {
    val KOLIN = WeatherLocation(
        id = "cz-kolin",
        name = "Kolín",
        country = "Czechia",
        admin1 = "Central Bohemia",
        latitude = 50.0281,
        longitude = 15.2006,
        timezone = "Europe/Prague",
    )

    val PRAGUE = WeatherLocation(
        id = "cz-prague",
        name = "Praha",
        country = "Czechia",
        admin1 = "Prague",
        latitude = 50.0755,
        longitude = 14.4378,
        timezone = "Europe/Prague",
    )
}
