package com.example.co_na_sebe_v2.domain.model

import kotlinx.serialization.Serializable
import java.util.Locale

@Serializable
data class CityCombination(
    val id: String,
    val name: String,
    val primaryCity: WeatherLocation,
    val secondaryCity: WeatherLocation,
    val weekdays: Set<Int> = emptySet(),
    val isRecurringCommute: Boolean = false,
    val commuteStartHour: Int = DEFAULT_COMMUTE_START_HOUR,
    val commuteEndHour: Int = DEFAULT_COMMUTE_END_HOUR,
) {
    val displayTitle: String
        get() = name.takeIf { it.isNotBlank() } ?: "${primaryCity.name} + ${secondaryCity.name}"

    val pairSubtitle: String
        get() = "${primaryCity.name} + ${secondaryCity.name}"

    val scheduleSummary: String
        get() = DayOfWeekUtil.formatWeekdays(weekdays)

    val normalizedCommuteStartHour: Int
        get() = commuteStartHour.coerceIn(MIN_COMMUTE_START_HOUR, MAX_COMMUTE_START_HOUR)

    val normalizedCommuteEndHour: Int
        get() = commuteEndHour.coerceIn(normalizedCommuteStartHour + 1, MAX_COMMUTE_END_HOUR)

    val commuteWindowLabel: String
        get() = formatCommuteHourRange(normalizedCommuteStartHour, normalizedCommuteEndHour)

    companion object {
        const val MIN_COMMUTE_START_HOUR = 0
        const val MAX_COMMUTE_START_HOUR = 23
        const val MIN_COMMUTE_END_HOUR = 1
        const val MAX_COMMUTE_END_HOUR = 24
        const val DEFAULT_COMMUTE_START_HOUR = 8
        const val DEFAULT_COMMUTE_END_HOUR = 18

        fun formatHourOfDay(hour: Int): String {
            val clamped = hour.coerceIn(MIN_COMMUTE_START_HOUR, MAX_COMMUTE_END_HOUR)
            return String.format(Locale.US, "%02d:00", clamped)
        }

        fun formatCommuteHourRange(startHour: Int, endHour: Int): String {
            val safeStart = startHour.coerceIn(MIN_COMMUTE_START_HOUR, MAX_COMMUTE_START_HOUR)
            val safeEnd = endHour.coerceIn(safeStart + 1, MAX_COMMUTE_END_HOUR)
            return "${formatHourOfDay(safeStart)}–${formatHourOfDay(safeEnd)}"
        }
    }
}

object DefaultCombinations {
    val WORK_COMMUTE = CityCombination(
        id = "default-kolin-praha",
        name = "Kolín + Praha",
        primaryCity = DefaultLocations.KOLIN,
        secondaryCity = DefaultLocations.PRAGUE,
        weekdays = DayOfWeekUtil.WORKDAYS,
        isRecurringCommute = false,
        commuteStartHour = CityCombination.DEFAULT_COMMUTE_START_HOUR,
        commuteEndHour = CityCombination.DEFAULT_COMMUTE_END_HOUR,
    )
}
