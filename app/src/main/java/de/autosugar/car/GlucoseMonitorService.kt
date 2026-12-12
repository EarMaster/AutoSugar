package de.autosugar.car

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.annotation.RequiresApi
import androidx.car.app.connection.CarConnection
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import dagger.hilt.android.AndroidEntryPoint
import de.autosugar.R
import de.autosugar.data.model.NightscoutProfile
import de.autosugar.data.model.RefreshCadence
import de.autosugar.data.repository.NightscoutRepository
import de.autosugar.data.storage.AppPreferencesDataStore
import de.autosugar.ui.MainActivity
import de.autosugar.widget.GlucoseWidget
import de.autosugar.widget.GlucoseWidgetReceiver
import de.autosugar.widget.WidgetSnapshotStore
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Keeps glucose readings fresh for the widget and fires alerts while Android Auto is connected.
 *
 * What it does at any moment is decided by [pollMode] from four facts: is a widget placed, is
 * *Start automatically when Android Auto connects* on, is Android Auto connected (and was the car
 * app opened), is the screen on. With nothing to do it stops itself, so users with neither a
 * widget nor the setting see exactly the pre-widget behaviour: the service runs only during a
 * drive, after the car app was opened. Alerts only ever fire in [PollMode.CAR]. See ADR 004.
 */
@AndroidEntryPoint
class GlucoseMonitorService : Service() {

    companion object {
        private const val CHANNEL_ID = "glucose_monitor"
        private const val ONGOING_NOTIF_ID = 1
        private const val ACTION_REFRESH = "de.autosugar.action.MONITOR_REFRESH"
        private const val ACTION_REEVALUATE = "de.autosugar.action.MONITOR_REEVALUATE"
        private const val EXTRA_SESSION = "de.autosugar.extra.SESSION"


        private val runningState = MutableStateFlow(false)

        /** Whether the service runs in this process; the widget observes it to offer "Tap to start". */
        val running: StateFlow<Boolean> = runningState.asStateFlow()

        val isRunning: Boolean get() = runningState.value

        /**
         * Starts the monitor, returning whether it was accepted. Android 12+ rejects
         * foreground-service starts it considers to come from the background, so callers are
         * expected to handle `false`. [sessionRequested] marks a start from the car app, which keeps
         * the pre-widget behaviour (alerts after opening the car app) for users without a widget.
         */
        fun start(context: Context, sessionRequested: Boolean = false): Boolean {
            val appContext = context.applicationContext
            val intent = Intent(appContext, GlucoseMonitorService::class.java)
                .putExtra(EXTRA_SESSION, sessionRequested)
            return try {
                ContextCompat.startForegroundService(appContext, intent)
                true
            } catch (_: IllegalStateException) {
                // ForegroundServiceStartNotAllowedException (API 31+) extends IllegalStateException.
                false
            } catch (_: SecurityException) {
                // Foreground service type not permitted for this app.
                false
            }
        }

        /** Fetch the active profile right away (widget tap). No-op unless running. */
        fun refresh(context: Context) = send(context, ACTION_REFRESH)

        /** Re-check whether monitoring is still wanted (widget removed, setting changed). No-op unless running. */
        fun reevaluate(context: Context) = send(context, ACTION_REEVALUATE)

        private fun send(context: Context, action: String) {
            if (!isRunning) return
            val appContext = context.applicationContext
            try {
                // The app holds a foreground service, so a plain start is allowed and reaches
                // onStartCommand of the running instance.
                appContext.startService(Intent(appContext, GlucoseMonitorService::class.java).setAction(action))
            } catch (_: IllegalStateException) {
            }
        }
    }

    @Inject lateinit var repository: NightscoutRepository
    @Inject lateinit var appPrefs: AppPreferencesDataStore
    @Inject lateinit var snapshotStore: WidgetSnapshotStore

    // Anything unexpected in a child (a Glance or DataStore failure) must not crash the process
    // and with it alerting; the next poll or evaluation simply tries again.
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, _ -> },
    )
    private val carConnection by lazy { CarConnection(this) }
    private val monitor by lazy { BackgroundAlertMonitor(this, repository) }
    private val poller by lazy {
        ProfilePoller(
            repository = repository,
            saveSnapshot = snapshotStore::save,
            refreshWidget = { GlucoseWidget.refreshAll(this) },
            checkAlerts = monitor::checkProfile,
        )
    }

    private var observing = false
    private var carConnected = false
    /** Until CarConnection has reported once, "not connected" is unknown, not a reason to stop. */
    private var connectionKnown = false
    private var sessionRequested = false
    private var autoStartSetting = false
    /** Like [connectionKnown]: until the setting was read, "off" is unknown, not a reason to stop. */
    private var settingKnown = false
    private var screenOn = true
    private var currentMode: PollMode? = null
    private var pollJob: Job? = null

    private val connectionObserver = Observer<Int> { type ->
        val connected = type == CarConnection.CONNECTION_TYPE_PROJECTION
        // A drive ended: the "car app was opened" marker belongs to that drive only.
        if (!connected) sessionRequested = false
        carConnected = connected
        connectionKnown = true
        evaluate(restart = false)
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOn = intent.action != Intent.ACTION_SCREEN_OFF
            // Screen on / unlock: restart polling so the widget shows a fresh reading at once.
            evaluate(restart = intent.action != Intent.ACTION_SCREEN_OFF)
        }
    }

    override fun onBind(intent: Intent): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        screenOn = (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // First thing, before anything that could throw or block: the system kills the process if a
        // service started with startForegroundService() has not posted its notification within ~5s.
        try {
            ServiceCompat.startForeground(this, ONGOING_NOTIF_ID, buildOngoingNotification(), foregroundType())
        } catch (_: RuntimeException) {
            // Android 12+ refuses startForeground() for a start it treats as coming from the
            // background — typically a START_STICKY restart after the process was killed. Give up
            // cleanly instead of crashing: the widget shows "Tap to start", and setting-only users
            // get the resume notification.
            stopSelf(startId)
            CoroutineScope(Dispatchers.Default).launch {
                runCatching { MonitorStarter.notifyResumeIfNeeded(applicationContext) }
                runCatching { GlucoseWidget.refreshAll(applicationContext) }
            }
            return START_NOT_STICKY
        }
        runningState.value = true

        if (intent?.getBooleanExtra(EXTRA_SESSION, false) == true) sessionRequested = true

        if (!observing) {
            observing = true
            carConnection.type.observeForever(connectionObserver)
            ContextCompat.registerReceiver(
                this,
                screenReceiver,
                IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_USER_PRESENT)
                },
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            scope.launch {
                appPrefs.autoStartWithAndroidAuto.collect { enabled ->
                    autoStartSetting = enabled
                    settingKnown = true
                    evaluate(restart = false)
                }
            }
            // A profile switch in the car, or an edit on the phone, changes what is polled.
            scope.launch {
                combine(repository.enabledProfilesFlow, repository.activeProfileId) { _, _ -> }
                    .collect {
                        evaluate(restart = true)
                        // A deleted or disabled profile must leave the widget now, even if nothing
                        // is polled afterwards or the next fetch fails.
                        runCatching { GlucoseWidget.refreshAll(this@GlucoseMonitorService) }
                    }
            }
        }
        // A null intent means the system restarted us (START_STICKY): just re-check whether we
        // are still wanted. A refresh (widget tap) restarts polling for an immediate fetch.
        evaluate(restart = intent?.action == ACTION_REFRESH)
        return START_STICKY
    }

    /**
     * Android 15+ caps a `dataSync` foreground service at six hours per 24-hour window. Only the
     * fallback mode ([ALWAYS_ON_MONITORING_ENABLED] off, or Android < 14) runs as `dataSync`. Stop
     * cleanly when that budget runs out and say so on the car screen.
     */
    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    override fun onTimeout(startId: Int, fgsType: Int) {
        GlucoseAlertManager(this).sendMonitoringStoppedAlert()
        stopSelf()
    }

    override fun onDestroy() {
        runningState.value = false
        if (observing) {
            carConnection.type.removeObserver(connectionObserver)
            unregisterReceiver(screenReceiver)
        }
        scope.cancel()
        super.onDestroy()
        // Let the widget switch to "Tap to start" now rather than at its next safety-net redraw.
        CoroutineScope(Dispatchers.Default).launch { runCatching { GlucoseWidget.refreshAll(applicationContext) } }
    }

    private fun foregroundType(): Int = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && ALWAYS_ON_MONITORING_ENABLED ->
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        // Below Android 14 there is no specialUse type, and dataSync carries none of the
        // Android 15 limits there.
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        else -> 0
    }

    private fun widgetPlaced(): Boolean =
        AppWidgetManager.getInstance(this)
            .getAppWidgetIds(ComponentName(this, GlucoseWidgetReceiver::class.java))
            .isNotEmpty()

    /** Re-decides the mode; restarts polling when it changed or when [restart] asks for a fresh fetch. */
    private fun evaluate(restart: Boolean) {
        val mode = pollMode(
            widgetPlaced = widgetPlaced(),
            autoStartSetting = autoStartSetting,
            carConnected = carConnected,
            sessionRequested = sessionRequested,
            screenOn = screenOn,
        )
        if (mode == PollMode.STOP) {
            if (connectionKnown && settingKnown) stopSelf()
            return
        }
        if (mode == currentMode && !restart) return
        currentMode = mode
        pollJob?.cancel()
        pollJob = when (mode) {
            PollMode.CAR -> scope.launch { pollProfiles(alerts = true) }
            PollMode.WIDGET -> scope.launch { pollProfiles(alerts = false) }
            PollMode.WAIT, PollMode.STOP -> null
        }
    }

    /**
     * One loop per watched profile, each waiting its own interval. In car mode the watched set is
     * every alert-enabled profile plus the active one; otherwise only the active one, for the widget.
     */
    private suspend fun pollProfiles(alerts: Boolean) = coroutineScope {
        val enabled = repository.enabledProfilesFlow.first()
        val active = repository.resolveActiveProfile()
        val watched = buildList {
            if (alerts) addAll(enabled.filter { it.alertsEnabled })
            if (active != null && none { it.id == active.id }) add(active)
        }
        watched.forEach { profile ->
            launch { pollLoop(profile, isWidgetProfile = profile.id == active?.id, alerts = alerts) }
        }
    }

    private suspend fun pollLoop(profile: NightscoutProfile, isWidgetProfile: Boolean, alerts: Boolean) {
        var readingTimes: List<Long> = emptyList()
        while (currentCoroutineContext().isActive) {
            readingTimes = poller.pollOnce(profile, isWidgetProfile, alerts) ?: readingTimes
            delay(RefreshCadence.nextDelayMs(profile, readingTimes, System.currentTimeMillis()))
        }
    }

    private fun createChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_monitor_name),
                // The ongoing notification is a status indicator, not an alert: keep it silent so
                // it never competes with the glucose alerts themselves.
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notif_channel_monitor_desc)
                setShowBadge(false)
            }
        )
    }

    private fun buildOngoingNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_profile_medical)
            .setContentTitle(getString(R.string.notif_monitor_title))
            .setContentText(getString(R.string.notif_monitor_text))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
            )
            .build()
}
