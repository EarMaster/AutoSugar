package de.autosugar.car

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import de.autosugar.R
import de.autosugar.data.storage.AppPreferencesDataStore
import de.autosugar.widget.GlucoseWidgetReceiver
import kotlinx.coroutines.flow.first

enum class StartOutcome { NOT_WANTED, STARTED, REFUSED_WIDGET, REFUSED_NOTIFY }

/**
 * What happened to a start attempt. A refused start with a widget placed needs nothing extra —
 * the widget itself shows "Tap to start" — while without a widget the user would never notice,
 * so they get a "tap to resume" notification (tapping a notification is an allowed start).
 */
fun startDecision(widgetPlaced: Boolean, autoStartSetting: Boolean, startAccepted: Boolean): StartOutcome = when {
    !widgetPlaced && !autoStartSetting -> StartOutcome.NOT_WANTED
    startAccepted -> StartOutcome.STARTED
    widgetPlaced -> StartOutcome.REFUSED_WIDGET
    else -> StartOutcome.REFUSED_NOTIFY
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface MonitorStarterEntryPoint {
    fun appPrefs(): AppPreferencesDataStore
}

/**
 * Starts [GlucoseMonitorService] when a widget is placed or *Start automatically when Android Auto
 * connects* is on — from boot, app updates, opening the phone app, placing a widget or turning
 * the setting on.
 */
object MonitorStarter {
    const val ACTION_RESUME = "de.autosugar.action.MONITOR_RESUME"
    private const val CHANNEL_ID = "glucose_monitor"
    private const val RESUME_NOTIF_ID = 3

    suspend fun startIfWanted(context: Context): StartOutcome {
        if (!ALWAYS_ON_MONITORING_ENABLED) return StartOutcome.NOT_WANTED
        val appContext = context.applicationContext
        val widgetPlaced = AppWidgetManager.getInstance(appContext)
            .getAppWidgetIds(ComponentName(appContext, GlucoseWidgetReceiver::class.java))
            .isNotEmpty()
        val setting = EntryPointAccessors.fromApplication(appContext, MonitorStarterEntryPoint::class.java)
            .appPrefs().autoStartWithAndroidAuto.first()
        if (!widgetPlaced && !setting) return StartOutcome.NOT_WANTED

        val outcome = startDecision(widgetPlaced, setting, GlucoseMonitorService.start(appContext))
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        when (outcome) {
            StartOutcome.REFUSED_NOTIFY -> postResumeNotification(appContext, nm)
            StartOutcome.STARTED -> nm.cancel(RESUME_NOTIF_ID)
            else -> Unit
        }
        return outcome
    }

    /** After a refused restart: setting-only users would never notice, so they get the resume notification. */
    suspend fun notifyResumeIfNeeded(context: Context) {
        val appContext = context.applicationContext
        val widgetPlaced = AppWidgetManager.getInstance(appContext)
            .getAppWidgetIds(ComponentName(appContext, GlucoseWidgetReceiver::class.java))
            .isNotEmpty()
        val setting = EntryPointAccessors.fromApplication(appContext, MonitorStarterEntryPoint::class.java)
            .appPrefs().autoStartWithAndroidAuto.first()
        if (startDecision(widgetPlaced, setting, startAccepted = false) == StartOutcome.REFUSED_NOTIFY) {
            postResumeNotification(appContext, appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
        }
    }

    private fun postResumeNotification(context: Context, nm: NotificationManager) {
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notif_channel_monitor_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = context.getString(R.string.notif_channel_monitor_desc)
                    setShowBadge(false)
                }
            )
        }
        val resume = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, MonitorBootReceiver::class.java).setAction(ACTION_RESUME),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        nm.notify(
            RESUME_NOTIF_ID,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_profile_medical)
                .setContentTitle(context.getString(R.string.notif_auto_start_paused_title))
                .setContentText(context.getString(R.string.notif_auto_start_paused_text))
                .setContentIntent(resume)
                .setAutoCancel(true)
                .build(),
        )
    }
}
