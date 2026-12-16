package com.example.co_na_sebe_v2.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.os.Bundle
import com.example.co_na_sebe_v2.CoNaSebeApp
import kotlinx.coroutines.launch

/**
 * Borderless, 100% transparent home screen widget displaying ONLY the static front-facing
 * character PNG matching the active location or active weekday two-city combination and the
 * persisted `0..selectedHorizonHours` slider window.
 * Tapping opens [com.example.co_na_sebe_v2.MainActivity].
 */
class WeatherCharacterWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        WeatherWidgetUpdater.schedulePeriodicUpdates(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        refreshWidgetsAsync(context, appWidgetManager, appWidgetIds)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle?,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        refreshWidgetsAsync(context, appWidgetManager, intArrayOf(appWidgetId))
    }

    private fun refreshWidgetsAsync(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val app = appContext as CoNaSebeApp

        app.applicationScope.launch {
            var synced = false
            try {
                // Immediately display the last persisted appearance (avoiding a flash to default)
                // and then sync with active DataStore location/weekday rules + selected horizon.
                WeatherWidgetUpdater.applyLastKnownAppearance(
                    context = appContext,
                    appWidgetManager = appWidgetManager,
                    widgetIds = appWidgetIds,
                )
                synced = WeatherWidgetUpdater.updateAllWidgets(
                    context = appContext,
                    forceRefresh = false,
                )
            } catch (_: Exception) {
                synced = false
            } finally {
                WeatherWidgetUpdater.schedulePeriodicUpdates(appContext)
                if (!synced) {
                    WeatherWidgetUpdater.enqueueImmediateRefresh(appContext, forceRefresh = false)
                }
                pendingResult.finish()
            }
        }
    }
}
