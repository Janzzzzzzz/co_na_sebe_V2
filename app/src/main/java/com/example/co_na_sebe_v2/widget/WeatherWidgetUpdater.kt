package com.example.co_na_sebe_v2.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.RemoteViews
import androidx.annotation.DrawableRes
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.co_na_sebe_v2.CoNaSebeApp
import com.example.co_na_sebe_v2.MainActivity
import com.example.co_na_sebe_v2.R
import com.example.co_na_sebe_v2.domain.evaluator.OutfitMapper
import com.example.co_na_sebe_v2.domain.evaluator.WeatherEvaluator
import com.example.co_na_sebe_v2.domain.model.CharacterAppearance
import java.util.concurrent.TimeUnit

object WeatherWidgetUpdater {

    private const val TAG = "WeatherWidgetSync"
    private const val PERIODIC_WORK_NAME = "weather_character_widget_periodic_sync"
    private const val IMMEDIATE_WORK_NAME = "weather_character_widget_immediate_sync"
    internal const val KEY_FORCE_REFRESH = "force_refresh"

    /**
     * Schedules periodic 30-minute background widget refreshes via WorkManager.
     * Periodic runs pass `forceRefresh = true` so the widget always pulls fresh hourly Open-Meteo
     * data rather than remaining pinned to the 45-minute cache across intervals.
     */
    fun schedulePeriodicUpdates(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val inputData = Data.Builder()
            .putBoolean(KEY_FORCE_REFRESH, true)
            .build()

        val request = PeriodicWorkRequestBuilder<WeatherWidgetWorker>(
            repeatInterval = 30,
            repeatIntervalTimeUnit = TimeUnit.MINUTES,
        )
            .setConstraints(constraints)
            .setInputData(inputData)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    /**
     * Enqueues an expedited one-time WorkManager sync to guarantee the widget reflects the latest
     * active location / weekday combination even if the user immediately backgrounds the app.
     */
    fun enqueueImmediateRefresh(
        context: Context,
        forceRefresh: Boolean = false,
    ) {
        val appWidgetManager = AppWidgetManager.getInstance(context)
        val ids = getWidgetIds(context, appWidgetManager)
        if (ids.isEmpty()) return

        val inputData = Data.Builder()
            .putBoolean(KEY_FORCE_REFRESH, forceRefresh)
            .build()

        val request = OneTimeWorkRequestBuilder<WeatherWidgetWorker>()
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(inputData)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    /**
     * Immediately pushes an already-evaluated [CharacterAppearance] from the app directly to
     * all placed widgets with zero WorkManager scheduling delay.
     */
    fun updateWidgetsWithAppearance(
        context: Context,
        appearance: CharacterAppearance,
    ) {
        val appWidgetManager = AppWidgetManager.getInstance(context)
        val widgetIds = getWidgetIds(context, appWidgetManager)
        if (widgetIds.isEmpty()) return

        applyDrawableToWidgets(
            context = context,
            appWidgetManager = appWidgetManager,
            widgetIds = widgetIds,
            drawableRes = OutfitMapper.widgetDrawableRes(appearance),
        )
    }

    /**
     * Loads the active location or weekday two-city combination AND the effective time window
     * from the shared DataStore repository (using [com.example.co_na_sebe_v2.domain.evaluator.CommuteWindowResolver]
     * for recurring commute routes, or the persisted manual range / Auto fallback otherwise),
     * evaluates the exact same range-bounded worst-case window & outfit/umbrella rules as the
     * main app, and updates all home screen widget instances.
     *
     * @return `true` if the active forecast was evaluated successfully, or `false` if offline
     *         fallback to the last persisted appearance was used.
     */
    suspend fun updateAllWidgets(
        context: Context,
        forceRefresh: Boolean = false,
    ): Boolean {
        val appWidgetManager = AppWidgetManager.getInstance(context)
        val widgetIds = getWidgetIds(context, appWidgetManager)
        if (widgetIds.isEmpty()) return true

        val app = context.applicationContext as CoNaSebeApp
        val liveAppearance = runCatching {
            val forecast = app.repository.loadActiveForecast(forceRefresh = forceRefresh)
            val commute = forecast.resolvedCommuteWindow
            val startHour = when {
                forecast.isAutoMode -> 0
                commute != null && commute.isRecurringCommute -> commute.startHourIndex
                else -> forecast.selectedStartHour
            }
            val endHour = when {
                forecast.isAutoMode -> 0
                commute != null && commute.isRecurringCommute -> commute.endHourIndex
                else -> forecast.selectedEndHour
            }
            val evaluatedRange = WeatherEvaluator.evaluateRange(
                hours = forecast.hours,
                startHour = startHour,
                endHour = endHour,
            )
            val appearance = evaluatedRange?.appearance
            Log.d(
                TAG,
                "Widget sync: title='${forecast.title}' auto=${forecast.isAutoMode} " +
                    "dual=${forecast.isDualCity} " +
                    "commute=${commute?.displayLabel ?: "none"} " +
                    "range=$startHour..$endHour " +
                    "minTemp=${evaluatedRange?.minApparentTemperatureC} " +
                    "maxRain=${evaluatedRange?.maxPrecipitationProbability}% -> $appearance",
            )
            appearance
        }.getOrNull()

        val resolvedAppearance = liveAppearance ?: app.repository.lastKnownWidgetAppearance()
        val drawableRes = resolvedAppearance?.let { OutfitMapper.widgetDrawableRes(it) }
            ?: R.drawable.widget_mild

        applyDrawableToWidgets(context, appWidgetManager, widgetIds, drawableRes)
        return liveAppearance != null
    }

    /**
     * Renders the last persisted appearance (if available) immediately without waiting for network,
     * used by [WeatherCharacterWidgetProvider.onUpdate] so launcher refreshes never flash a wrong
     * hardcoded outfit.
     */
    suspend fun applyLastKnownAppearance(
        context: Context,
        appWidgetManager: AppWidgetManager,
        widgetIds: IntArray,
    ) {
        if (widgetIds.isEmpty()) return
        val app = context.applicationContext as CoNaSebeApp
        val appearance = app.repository.lastKnownWidgetAppearance()
        val drawableRes = appearance?.let { OutfitMapper.widgetDrawableRes(it) }
            ?: R.drawable.widget_mild
        applyDrawableToWidgets(context, appWidgetManager, widgetIds, drawableRes)
    }

    fun applyDrawableToWidgets(
        context: Context,
        appWidgetManager: AppWidgetManager,
        widgetIds: IntArray,
        @DrawableRes drawableRes: Int,
    ) {
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val trimmedBitmap = WidgetBitmapTrimmer.loadTrimmedWidgetBitmap(context, drawableRes)

        widgetIds.forEach { appWidgetId ->
            val views = RemoteViews(context.packageName, R.layout.widget_character_layout).apply {
                if (trimmedBitmap != null) {
                    setImageViewBitmap(R.id.widget_character_image, trimmedBitmap)
                } else {
                    setImageViewResource(R.id.widget_character_image, drawableRes)
                }
                setOnClickPendingIntent(R.id.widget_root, pendingIntent)
                setOnClickPendingIntent(R.id.widget_character_image, pendingIntent)
            }
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    private fun getWidgetIds(
        context: Context,
        appWidgetManager: AppWidgetManager,
    ): IntArray {
        val component = ComponentName(context, WeatherCharacterWidgetProvider::class.java)
        return appWidgetManager.getAppWidgetIds(component)
    }
}
