package com.example.co_na_sebe_v2.domain.evaluator

import com.example.co_na_sebe_v2.domain.model.CityCombination
import com.example.co_na_sebe_v2.domain.model.EvaluatedHourWeather
import com.example.co_na_sebe_v2.domain.model.HourlyWeatherPoint
import com.example.co_na_sebe_v2.domain.model.ResolvedCommuteWindow
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Single shared pure resolver for fixed daily commute time-windows used identically by both the
 * main app ([com.example.co_na_sebe_v2.data.repository.WeatherRepository] / ViewModel) and the
 * home screen widget ([com.example.co_na_sebe_v2.widget.WeatherWidgetUpdater] / Worker).
 *
 * Rules given the location's current local time (`nowMillis` adjusted by `utcOffsetSeconds`):
 * - If `isRecurringCommute` is `true`:
 *   - Before `commuteStartHour` (e.g., 06:30 for 08:00–18:00):
 *     evaluates today's full window `[today start .. today end]`.
 *   - During the window (e.g., 10:00 for 08:00–18:00):
 *     evaluates only the remaining portion `[current hour .. today end]` (`10:00–18:00`, never drifting).
 *   - After `commuteEndHour` (e.g., 18:01 or 19:00 for 08:00–18:00):
 *     automatically rolls over to tomorrow's full window `[tomorrow start .. tomorrow end]`.
 * - If `isRecurringCommute` is `false`:
 *   - If the fixed window has already ended (`now` is past `commuteEndHour`):
 *     automatically falls back to Auto mode (`0..0` / current hour, `fellBackToAuto = true`).
 */
object CommuteWindowResolver {

    fun resolveForCombination(
        combination: CityCombination,
        nowMillis: Long,
        utcOffsetSeconds: Int,
        hours: List<EvaluatedHourWeather>,
    ): ResolvedCommuteWindow = resolve(
        isRecurringCommute = combination.isRecurringCommute,
        commuteStartHour = combination.normalizedCommuteStartHour,
        commuteEndHour = combination.normalizedCommuteEndHour,
        nowMillis = nowMillis,
        utcOffsetSeconds = utcOffsetSeconds,
        isoTimes = hours.map { it.isoTime },
    )

    fun resolveForPoints(
        isRecurringCommute: Boolean,
        commuteStartHour: Int,
        commuteEndHour: Int,
        nowMillis: Long,
        utcOffsetSeconds: Int,
        points: List<HourlyWeatherPoint>,
    ): ResolvedCommuteWindow = resolve(
        isRecurringCommute = isRecurringCommute,
        commuteStartHour = commuteStartHour,
        commuteEndHour = commuteEndHour,
        nowMillis = nowMillis,
        utcOffsetSeconds = utcOffsetSeconds,
        isoTimes = points.map { it.isoTime },
    )

    fun resolve(
        isRecurringCommute: Boolean,
        commuteStartHour: Int,
        commuteEndHour: Int,
        nowMillis: Long,
        utcOffsetSeconds: Int,
        isoTimes: List<String>,
    ): ResolvedCommuteWindow {
        val safeStart = commuteStartHour.coerceIn(
            CityCombination.MIN_COMMUTE_START_HOUR,
            CityCombination.MAX_COMMUTE_START_HOUR,
        )
        val safeEnd = commuteEndHour.coerceIn(
            safeStart + 1,
            CityCombination.MAX_COMMUTE_END_HOUR,
        )

        val localCal = localCalendar(nowMillis, utcOffsetSeconds)
        val currentHour = localCal.get(Calendar.HOUR_OF_DAY) // 0..23
        val currentMinute = localCal.get(Calendar.MINUTE) // 0..59

        val isBeforeStart = currentHour < safeStart
        val isAfterEnd = currentHour > safeEnd || (currentHour == safeEnd && currentMinute > 0)

        if (!isRecurringCommute && isAfterEnd) {
            return ResolvedCommuteWindow(
                startHourIndex = 0,
                endHourIndex = 0,
                effectiveStartHourOfDay = currentHour,
                effectiveEndHourOfDay = currentHour,
                configuredStartHourOfDay = safeStart,
                configuredEndHourOfDay = safeEnd,
                isTomorrow = false,
                isRecurringCommute = false,
                fellBackToAuto = true,
            )
        }

        val targetDayOffset: Int
        val effectiveStartHourOfDay: Int
        val effectiveEndHourOfDay: Int
        val isTomorrow: Boolean

        when {
            isBeforeStart -> {
                targetDayOffset = 0
                effectiveStartHourOfDay = safeStart
                effectiveEndHourOfDay = safeEnd
                isTomorrow = false
            }

            isAfterEnd -> {
                // isRecurringCommute == true: roll over to tomorrow's full commute window.
                targetDayOffset = 1
                effectiveStartHourOfDay = safeStart
                effectiveEndHourOfDay = safeEnd
                isTomorrow = true
            }

            else -> {
                // During today's window: evaluate remaining portion [currentHour .. today safeEnd].
                targetDayOffset = 0
                effectiveStartHourOfDay = currentHour
                effectiveEndHourOfDay = safeEnd
                isTomorrow = false
            }
        }

        val startIso = formatTargetIsoHour(localCal, targetDayOffset, effectiveStartHourOfDay)
        val endIso = formatTargetIsoHour(localCal, targetDayOffset, effectiveEndHourOfDay)

        val fallbackStartDelta = (targetDayOffset * 24 + effectiveStartHourOfDay - currentHour)
            .coerceAtLeast(0)
        val fallbackEndDelta = (targetDayOffset * 24 + effectiveEndHourOfDay - currentHour)
            .coerceAtLeast(fallbackStartDelta)

        val maxIndex = (isoTimes.size - 1).coerceAtLeast(0)
        val startIndex = if (isoTimes.isEmpty()) {
            fallbackStartDelta
        } else {
            val matched = isoTimes.indexOf(startIso)
            (if (matched >= 0) matched else fallbackStartDelta).coerceIn(0, maxIndex)
        }
        val endIndex = if (isoTimes.isEmpty()) {
            fallbackEndDelta
        } else {
            val matched = isoTimes.indexOf(endIso)
            (if (matched >= 0) matched else fallbackEndDelta).coerceIn(startIndex, maxIndex)
        }

        return ResolvedCommuteWindow(
            startHourIndex = startIndex,
            endHourIndex = endIndex,
            effectiveStartHourOfDay = effectiveStartHourOfDay,
            effectiveEndHourOfDay = effectiveEndHourOfDay,
            configuredStartHourOfDay = safeStart,
            configuredEndHourOfDay = safeEnd,
            isTomorrow = isTomorrow,
            isRecurringCommute = isRecurringCommute,
            fellBackToAuto = false,
        )
    }

    /**
     * Returns `true` if a non-recurring manual window has passed its recorded end timestamp.
     */
    fun hasNonRecurringWindowEnded(
        windowEndEpochMillis: Long?,
        nowMillis: Long,
    ): Boolean = windowEndEpochMillis != null && nowMillis > windowEndEpochMillis

    /**
     * Converts a local ISO hourly timestamp (e.g., `"2026-12-16T18:00"`) and Open-Meteo
     * [utcOffsetSeconds] into UTC epoch milliseconds for accurate expiration checks.
     */
    fun parseIsoHourToEpochMillis(
        isoTime: String,
        utcOffsetSeconds: Int,
    ): Long? {
        val parts = isoTime.split('T')
        if (parts.size != 2) return null
        val dateParts = parts[0].split('-')
        val timeParts = parts[1].split(':')
        if (dateParts.size != 3 || timeParts.size < 2) return null
        val year = dateParts[0].toIntOrNull() ?: return null
        val month = dateParts[1].toIntOrNull() ?: return null
        val day = dateParts[2].toIntOrNull() ?: return null
        val hour = timeParts[0].toIntOrNull() ?: return null
        val minute = timeParts[1].toIntOrNull() ?: 0

        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(year, month - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis - utcOffsetSeconds * 1000L
    }

    private fun localCalendar(nowMillis: Long, utcOffsetSeconds: Int): Calendar {
        return Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            timeInMillis = nowMillis + utcOffsetSeconds * 1000L
        }
    }

    private fun formatTargetIsoHour(
        baseLocalCal: Calendar,
        dayOffset: Int,
        hourOfDay: Int,
    ): String {
        val cal = (baseLocalCal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_MONTH, dayOffset)
            add(Calendar.HOUR_OF_DAY, hourOfDay)
        }
        return String.format(
            Locale.US,
            "%04d-%02d-%02dT%02d:00",
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
            cal.get(Calendar.HOUR_OF_DAY),
        )
    }
}
