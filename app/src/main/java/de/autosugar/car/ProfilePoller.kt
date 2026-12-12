package de.autosugar.car

import de.autosugar.data.model.GlucoseEntry
import de.autosugar.data.model.GlucoseThresholds
import de.autosugar.data.model.NightscoutProfile
import de.autosugar.data.model.RefreshCadence
import de.autosugar.data.repository.NightscoutRepository
import de.autosugar.widget.WidgetSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/**
 * One poll of one profile for [GlucoseMonitorService], kept free of Android types so its rules
 * are unit-tested:
 *
 * - the widget profile's widget is redrawn after **every** poll, failures included, so its age
 *   and stale marking move on while Nightscout is unreachable;
 * - alerts are checked only when [pollOnce] is asked to;
 * - a failing snapshot write or redraw never escapes — it must not take alerting down with it.
 */
class ProfilePoller(
    private val repository: NightscoutRepository,
    private val saveSnapshot: suspend (WidgetSnapshot) -> Unit,
    private val refreshWidget: suspend () -> Unit,
    private val checkAlerts: (NightscoutProfile, GlucoseEntry, GlucoseThresholds) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    companion object {
        /** How much history the widget graph shows. */
        const val GRAPH_WINDOW_MS = 3 * 60 * 60_000L
    }

    /** Returns the reading timestamps seen (for cadence detection), or `null` if the reading could not be fetched. */
    suspend fun pollOnce(profile: NightscoutProfile, isWidgetProfile: Boolean, alerts: Boolean): List<Long>? {
        try {
            return fetch(profile, isWidgetProfile, alerts)
        } finally {
            if (isWidgetProfile) quietly { refreshWidget() }
        }
    }

    private suspend fun fetch(profile: NightscoutProfile, isWidgetProfile: Boolean, alerts: Boolean): List<Long>? =
        coroutineScope {
            val startedAt = now()
            val entryResult = async { repository.getCurrentEntry(profile.id) }
            val thresholdsResult = async { repository.getThresholds(profile.id) }
            val historyResult = async {
                if (isWidgetProfile) repository.getHistorySince(profile.id, startedAt - GRAPH_WINDOW_MS)
                else repository.getHistory(profile.id, count = RefreshCadence.SAMPLE_SIZE)
            }
            val entry = entryResult.await().getOrNull() ?: return@coroutineScope null
            val thresholds = thresholdsResult.await().getOrNull()
            val history = historyResult.await().getOrNull().orEmpty().sortedBy { it.dateMs }

            if (alerts && profile.alertsEnabled && thresholds != null) {
                quietly { checkAlerts(profile, entry, thresholds) }
            }
            if (isWidgetProfile && thresholds != null) {
                quietly {
                    saveSnapshot(
                        WidgetSnapshot(
                            profileId = profile.id,
                            displayName = profile.displayName,
                            icon = profile.icon,
                            unit = profile.unit,
                            latest = entry,
                            history = history,
                            thresholds = thresholds,
                            fetchedAtMs = startedAt,
                        )
                    )
                }
            }
            (history.map { it.dateMs } + entry.dateMs).distinct().sorted()
        }

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Logged nowhere on purpose: the next poll retries, and the widget turns stale on its own.
        }
    }
}
