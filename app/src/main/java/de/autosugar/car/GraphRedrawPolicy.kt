package de.autosugar.car

/**
 * Whether the glucose graph — in the car app's main screen and in the widget alike — is held back
 * until the newest reading is at least [MIN_GRAPH_ADVANCE_MS] newer than the one on screen.
 *
 * Off: the graph is redrawn once per new sensor reading, which for 1-minute sensors means once a
 * minute. The brake was introduced because the Android for Cars guidelines allow a single
 * *static* image for content context on the car screen, and some uploaders push every minute.
 * Redrawing per reading is a deliberate, accepted risk (product decision 2026-12): if Google Play
 * rejects the car app on that ground, set this to `true` — one line restores the old behaviour
 * for both the car screen and the widget.
 */
const val GRAPH_REDRAW_THROTTLE_ENABLED = false

/**
 * How much newer the latest reading must be than the one the graph currently shows before the
 * image is redrawn, when [GRAPH_REDRAW_THROTTLE_ENABLED] is on. Just under the five minutes a
 * sensor reports at, so ordinary jitter (a reading landing 4:52 after the last) doesn't cost a
 * redraw.
 */
const val MIN_GRAPH_ADVANCE_MS = 4 * 60_000L + 30_000L

/**
 * Decides on *reading* timestamps, never on polls: a poll that brings no newer reading never
 * redraws. Nothing on screen yet, or a changed scale (unit or thresholds — a user or server
 * action, not data churn), always draws at once.
 */
fun shouldRedrawGraph(
    renderedNewestMs: Long?,
    newestMs: Long,
    scaleChanged: Boolean,
    throttle: Boolean = GRAPH_REDRAW_THROTTLE_ENABLED,
): Boolean = when {
    renderedNewestMs == null || scaleChanged -> true
    throttle -> newestMs - renderedNewestMs >= MIN_GRAPH_ADVANCE_MS
    else -> newestMs > renderedNewestMs
}
