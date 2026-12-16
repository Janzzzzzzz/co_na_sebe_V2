package com.example.co_na_sebe_v2.domain.model

import kotlinx.serialization.Serializable

@Serializable
data class CityCombination(
    val id: String,
    val name: String,
    val primaryCity: WeatherLocation,
    val secondaryCity: WeatherLocation,
    val weekdays: Set<Int> = emptySet(),
) {
    val displayTitle: String
        get() = name.takeIf { it.isNotBlank() } ?: "${primaryCity.name} + ${secondaryCity.name}"

    val pairSubtitle: String
        get() = "${primaryCity.name} + ${secondaryCity.name}"

    val scheduleSummary: String
        get() = DayOfWeekUtil.formatWeekdays(weekdays)
}

object DefaultCombinations {
    val WORK_COMMUTE = CityCombination(
        id = "default-kolin-praha",
        name = "Kolín + Praha",
        primaryCity = DefaultLocations.KOLIN,
        secondaryCity = DefaultLocations.PRAGUE,
        weekdays = DayOfWeekUtil.WORKDAYS,
    )
}
