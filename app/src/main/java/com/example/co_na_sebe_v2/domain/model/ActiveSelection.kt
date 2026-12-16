package com.example.co_na_sebe_v2.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
sealed interface ActiveSelection {
    @Serializable
    @SerialName("single")
    data class SingleLocation(
        val location: WeatherLocation,
    ) : ActiveSelection

    @Serializable
    @SerialName("dual")
    data class DualCities(
        val primary: WeatherLocation,
        val secondary: WeatherLocation,
        val combinationId: String? = null,
        val label: String? = null,
    ) : ActiveSelection {
        val displayTitle: String
            get() = label?.takeIf { it.isNotBlank() } ?: "${primary.name} + ${secondary.name}"
    }
}
