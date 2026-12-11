package de.autosugar.data.model

/**
 * How often a profile is polled.
 *
 * A profile's [NightscoutProfile.refreshIntervalSeconds] is either a fixed value the user chose,
 * applied exactly as set, or `null` for *Automatic*: the cadence is then read from the source's
 * own readings — the median gap between the most recent ones — so a 1-minute sensor is polled
 * every minute and a 5-minute sensor every five. The median keeps a single multi-hour outage from
 * moving the result, and the 5-minute cap guarantees that data resuming after an outage shows up
 * within five minutes.
 */
object RefreshCadence {
    const val MIN_AUTO_SECONDS = 60
    const val MAX_AUTO_SECONDS = 300

    /** How many of the newest readings feed the median. */
    const val SAMPLE_SIZE = 12

    /** Median gap between the newest readings in seconds, clamped; `null` with fewer than 3 readings. */
    fun detectSeconds(readingTimesMs: List<Long>): Int? {
        val newest = readingTimesMs.distinct().sorted().takeLast(SAMPLE_SIZE)
        val gaps = newest.zipWithNext { a, b -> b - a }.filter { it > 0 }.sorted()
        if (gaps.size < 2) return null
        val mid = gaps.size / 2
        val medianMs = if (gaps.size % 2 == 1) gaps[mid] else (gaps[mid - 1] + gaps[mid]) / 2
        return (medianMs / 1000L).toInt().coerceIn(MIN_AUTO_SECONDS, MAX_AUTO_SECONDS)
    }

    /** The interval a profile is actually polled at, given its recent reading timestamps. */
    fun effectiveSeconds(profile: NightscoutProfile, readingTimesMs: List<Long>): Int =
        profile.refreshIntervalSeconds ?: detectSeconds(readingTimesMs) ?: MIN_AUTO_SECONDS

    /** Poll this long after the next reading is expected, so it has reached Nightscout. */
    private const val PHASE_OFFSET_MS = 10_000L
    private const val MIN_PHASED_DELAY_MS = 15_000L

    /**
     * How long to wait before polling [profile] again.
     *
     * A fixed interval is used as set. *Automatic* aims at the next expected reading —
     * newest reading + cadence + a short offset — instead of `now + cadence`, which would pick a
     * reading up as much as a whole cadence late (minutes, for a 5-minute sensor). Once a reading
     * is overdue it is polled every [MIN_AUTO_SECONDS] until it arrives.
     */
    fun nextDelayMs(profile: NightscoutProfile, readingTimesMs: List<Long>, nowMs: Long): Long {
        val cadenceMs = effectiveSeconds(profile, readingTimesMs) * 1000L
        if (profile.refreshIntervalSeconds != null) return cadenceMs
        val newest = readingTimesMs.maxOrNull() ?: return cadenceMs
        val delay = newest + cadenceMs + PHASE_OFFSET_MS - nowMs
        return when {
            nowMs - newest > cadenceMs + PHASE_OFFSET_MS -> MIN_AUTO_SECONDS * 1000L
            else -> delay.coerceIn(MIN_PHASED_DELAY_MS, cadenceMs)
        }
    }

    /**
     * Interval for a loop that checks several profiles without per-profile history: the fastest
     * of them, an Automatic profile counting as [MIN_AUTO_SECONDS].
     */
    fun loopSeconds(profiles: List<NightscoutProfile>): Int =
        profiles.minOfOrNull { it.refreshIntervalSeconds ?: MIN_AUTO_SECONDS } ?: MIN_AUTO_SECONDS
}
