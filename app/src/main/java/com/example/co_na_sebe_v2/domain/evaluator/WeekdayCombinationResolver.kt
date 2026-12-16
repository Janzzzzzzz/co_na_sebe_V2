package com.example.co_na_sebe_v2.domain.evaluator

import com.example.co_na_sebe_v2.domain.model.ActiveSelection
import com.example.co_na_sebe_v2.domain.model.CityCombination
import com.example.co_na_sebe_v2.domain.model.DayOfWeekUtil
import com.example.co_na_sebe_v2.domain.model.DefaultLocations

data class ResolvedTarget(
    val selection: ActiveSelection,
    val isAutoWeekdayActive: Boolean,
    val matchedCombination: CityCombination? = null,
)

/**
 * Resolves the active location or dual-city combination.
 *
 * When [autoWeekdayEnabled] is true and a saved combination matches [todayIsoWeekday],
 * that combination is activated automatically. Otherwise falls back to [manualSelection].
 */
object WeekdayCombinationResolver {

    fun resolve(
        autoWeekdayEnabled: Boolean,
        savedCombinations: List<CityCombination>,
        manualSelection: ActiveSelection?,
        todayIsoWeekday: Int = DayOfWeekUtil.todayIsoWeekday(),
    ): ResolvedTarget {
        if (autoWeekdayEnabled) {
            val matched = savedCombinations.firstOrNull { todayIsoWeekday in it.weekdays }
            if (matched != null) {
                return ResolvedTarget(
                    selection = ActiveSelection.DualCities(
                        primary = matched.primaryCity,
                        secondary = matched.secondaryCity,
                        combinationId = matched.id,
                        label = matched.displayTitle,
                    ),
                    isAutoWeekdayActive = true,
                    matchedCombination = matched,
                )
            }
        }

        val fallback = manualSelection ?: ActiveSelection.SingleLocation(DefaultLocations.PRAGUE)
        val matchedManual = (fallback as? ActiveSelection.DualCities)?.combinationId?.let { id ->
            savedCombinations.firstOrNull { it.id == id }
        }
        return ResolvedTarget(
            selection = fallback,
            isAutoWeekdayActive = false,
            matchedCombination = matchedManual,
        )
    }
}
