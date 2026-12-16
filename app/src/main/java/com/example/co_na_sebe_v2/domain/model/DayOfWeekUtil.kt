package com.example.co_na_sebe_v2.domain.model

import java.util.Calendar

/**
 * API 24-safe ISO-8601 weekday helpers (1 = Monday .. 7 = Sunday).
 */
object DayOfWeekUtil {
    const val MONDAY = 1
    const val TUESDAY = 2
    const val WEDNESDAY = 3
    const val THURSDAY = 4
    const val FRIDAY = 5
    const val SATURDAY = 6
    const val SUNDAY = 7

    val ALL_DAYS: List<Int> = listOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY, SATURDAY, SUNDAY)
    val WORKDAYS: Set<Int> = setOf(MONDAY, TUESDAY, WEDNESDAY, THURSDAY, FRIDAY)
    val WEEKEND: Set<Int> = setOf(SATURDAY, SUNDAY)

    fun todayIsoWeekday(nowMillis: Long = System.currentTimeMillis()): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        return when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> MONDAY
            Calendar.TUESDAY -> TUESDAY
            Calendar.WEDNESDAY -> WEDNESDAY
            Calendar.THURSDAY -> THURSDAY
            Calendar.FRIDAY -> FRIDAY
            Calendar.SATURDAY -> SATURDAY
            Calendar.SUNDAY -> SUNDAY
            else -> MONDAY
        }
    }

    fun shortName(isoDay: Int): String = when (isoDay) {
        MONDAY -> "Mon"
        TUESDAY -> "Tue"
        WEDNESDAY -> "Wed"
        THURSDAY -> "Thu"
        FRIDAY -> "Fri"
        SATURDAY -> "Sat"
        SUNDAY -> "Sun"
        else -> ""
    }

    fun singleLetter(isoDay: Int): String = when (isoDay) {
        MONDAY -> "M"
        TUESDAY -> "T"
        WEDNESDAY -> "W"
        THURSDAY -> "T"
        FRIDAY -> "F"
        SATURDAY -> "S"
        SUNDAY -> "S"
        else -> ""
    }

    fun formatWeekdays(days: Set<Int>): String {
        val sorted = days.filter { it in MONDAY..SUNDAY }.sorted()
        if (sorted.isEmpty()) return "Manual only"
        if (sorted.size == 7) return "Every day"
        if (sorted.toSet() == WORKDAYS) return "Mon–Fri"
        if (sorted.toSet() == WEEKEND) return "Sat–Sun"

        // Collapse contiguous runs of length >= 3 (e.g. Mon–Thu)
        val parts = mutableListOf<String>()
        var i = 0
        while (i < sorted.size) {
            val start = sorted[i]
            var end = start
            while (i + 1 < sorted.size && sorted[i + 1] == end + 1) {
                i++
                end = sorted[i]
            }
            when {
                end - start >= 2 -> parts += "${shortName(start)}–${shortName(end)}"
                end - start == 1 -> {
                    parts += shortName(start)
                    parts += shortName(end)
                }
                else -> parts += shortName(start)
            }
            i++
        }
        return parts.joinToString(", ")
    }
}
