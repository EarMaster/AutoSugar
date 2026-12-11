package de.autosugar.widget

import de.autosugar.data.model.GlucoseUnit
import de.autosugar.data.model.ProfileIcon

/** Same threshold as the car screen and the alert monitor: ≥2 missed 5-minute readings. */
const val WIDGET_STALE_AFTER_MS = 12 * 60_000L

/** Everything the widget shows, derived without Android dependencies so it can be unit-tested. */
sealed interface WidgetUiState {
    /** No enabled profile. Status only — never an instruction pointing at the phone (ADR 002). */
    data object NotSetUp : WidgetUiState

    /** Monitoring runs but has not delivered a reading for the active profile yet. */
    data object Loading : WidgetUiState

    /** Monitoring is not running and there is nothing to show: one tap starts it. */
    data object TapToStartNoData : WidgetUiState

    data class Reading(
        val name: String,
        val icon: ProfileIcon,
        val value: String,
        val unit: GlucoseUnit,
        val delta: String?,
        val readingTimeMs: Long,
        val ageMinutes: Int,
        val stale: Boolean,
        /** Monitoring is not running: the value is kept, and the widget invites a tap. */
        val tapToStart: Boolean,
        val snapshot: WidgetSnapshot,
    ) : WidgetUiState
}

fun widgetUiState(
    snapshot: WidgetSnapshot?,
    enabledProfileIds: Set<String>,
    monitoringRunning: Boolean,
    nowMs: Long,
): WidgetUiState {
    if (enabledProfileIds.isEmpty()) return WidgetUiState.NotSetUp
    // A snapshot of a profile that has since been deleted or disabled must never be shown.
    if (snapshot == null || snapshot.profileId !in enabledProfileIds) {
        return if (monitoringRunning) WidgetUiState.Loading else WidgetUiState.TapToStartNoData
    }
    val latest = snapshot.latest
    val ageMs = (nowMs - latest.dateMs).coerceAtLeast(0L)
    return WidgetUiState.Reading(
        name = snapshot.displayName,
        icon = snapshot.icon,
        value = latest.displayValue(snapshot.unit),
        unit = snapshot.unit,
        delta = latest.displayDelta(snapshot.unit),
        readingTimeMs = latest.dateMs,
        ageMinutes = (ageMs / 60_000L).toInt(),
        stale = ageMs > WIDGET_STALE_AFTER_MS,
        tapToStart = !monitoringRunning,
        snapshot = snapshot,
    )
}
