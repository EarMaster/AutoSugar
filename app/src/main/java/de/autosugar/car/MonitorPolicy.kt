package de.autosugar.car

/**
 * Whether monitoring may run outside a drive at all (widget updates at home, waiting for Android
 * Auto to connect). Needs the `specialUse` foreground-service type and its Play Console
 * justification. If Google Play rejects that, set this to `false`: the service falls back to the
 * pre-widget behaviour — `dataSync`, running only while Android Auto is connected after the car app
 * was opened — and the widget is then updated during drives only. See ADR 004.
 */
const val ALWAYS_ON_MONITORING_ENABLED = true

enum class PollMode {
    /** Android Auto connected: poll alert-enabled profiles and the active one, and alert. */
    CAR,

    /** No car, widget visible on a screen that is on: poll the active profile, never alert. */
    WIDGET,

    /** Keep running but poll nothing — screen off, or only waiting for Android Auto to connect. */
    WAIT,

    /** Nothing needs monitoring: the service stops itself. */
    STOP,
}

/**
 * Decides what the monitor does. Pure, so every combination in the spec's alert table is a unit
 * test. Alerts only ever fire in [PollMode.CAR].
 */
fun pollMode(
    widgetPlaced: Boolean,
    autoStartSetting: Boolean,
    carConnected: Boolean,
    sessionRequested: Boolean,
    screenOn: Boolean,
    alwaysOn: Boolean = ALWAYS_ON_MONITORING_ENABLED,
): PollMode = when {
    carConnected && (sessionRequested || (alwaysOn && (widgetPlaced || autoStartSetting))) -> PollMode.CAR
    !alwaysOn -> PollMode.STOP
    widgetPlaced && screenOn -> PollMode.WIDGET
    widgetPlaced || autoStartSetting -> PollMode.WAIT
    else -> PollMode.STOP
}
