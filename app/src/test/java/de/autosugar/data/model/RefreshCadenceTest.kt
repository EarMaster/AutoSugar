package de.autosugar.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RefreshCadenceTest {

    private val profile = NightscoutProfile(
        id = "p", displayName = "P", baseUrl = "https://x.test", apiToken = "",
    )

    private fun series(count: Int, stepMs: Long, start: Long = 1_000_000L) =
        (0 until count).map { start + it * stepMs }

    @Test
    fun `one-minute readings detect 60`() {
        assertEquals(60, RefreshCadence.detectSeconds(series(12, 60_000L)))
    }

    @Test
    fun `five-minute readings detect 300`() {
        assertEquals(300, RefreshCadence.detectSeconds(series(12, 300_000L)))
    }

    @Test
    fun `a three-hour outage does not move the median`() {
        val beforeGap = series(6, 300_000L)
        val afterGap = series(6, 300_000L, start = beforeGap.last() + 3 * 3_600_000L)
        assertEquals(300, RefreshCadence.detectSeconds(beforeGap + afterGap))
    }

    @Test
    fun `duplicate and unordered timestamps are ignored`() {
        val s = series(12, 60_000L)
        val messy = (s + s.take(4)).shuffled(java.util.Random(7))
        assertEquals(60, RefreshCadence.detectSeconds(messy))
    }

    @Test
    fun `faster than one minute clamps to 60`() {
        assertEquals(60, RefreshCadence.detectSeconds(series(12, 30_000L)))
    }

    @Test
    fun `slower than five minutes clamps to 300`() {
        assertEquals(300, RefreshCadence.detectSeconds(series(12, 900_000L)))
    }

    @Test
    fun `fewer than three readings yields null`() {
        assertNull(RefreshCadence.detectSeconds(series(2, 60_000L)))
    }

    @Test
    fun `fixed interval is used unclamped`() {
        assertEquals(
            30,
            RefreshCadence.effectiveSeconds(profile.copy(refreshIntervalSeconds = 30), series(12, 300_000L)),
        )
    }

    @Test
    fun `automatic uses the detected cadence`() {
        assertEquals(300, RefreshCadence.effectiveSeconds(profile, series(12, 300_000L)))
    }

    @Test
    fun `automatic without enough readings uses 60`() {
        assertEquals(60, RefreshCadence.effectiveSeconds(profile, emptyList()))
    }

    @Test
    fun `loopSeconds takes the fastest profile`() {
        val fixed = profile.copy(id = "f", refreshIntervalSeconds = 120)
        assertEquals(60, RefreshCadence.loopSeconds(listOf(fixed, profile)))
    }

    @Test
    fun `loopSeconds honours a fixed 30`() {
        assertEquals(30, RefreshCadence.loopSeconds(listOf(profile.copy(refreshIntervalSeconds = 30))))
    }

    @Test
    fun `loopSeconds of no profiles is 60`() {
        assertEquals(60, RefreshCadence.loopSeconds(emptyList()))
    }

    // nextDelayMs — aim the next poll at the next expected reading, not at now + cadence.

    private val fiveMin = series(12, 300_000L)
    private val latest = fiveMin.last()

    @Test
    fun `automatic waits until just after the next expected reading`() {
        assertEquals(280_000L, RefreshCadence.nextDelayMs(profile, fiveMin, nowMs = latest + 30_000L))
    }

    @Test
    fun `a reading that just arrived waits one cadence`() {
        assertEquals(300_000L, RefreshCadence.nextDelayMs(profile, fiveMin, nowMs = latest))
    }

    @Test
    fun `a reading that is almost due waits at least 15 seconds`() {
        assertEquals(15_000L, RefreshCadence.nextDelayMs(profile, fiveMin, nowMs = latest + 295_000L))
    }

    @Test
    fun `an overdue reading is polled every minute`() {
        assertEquals(60_000L, RefreshCadence.nextDelayMs(profile, fiveMin, nowMs = latest + 420_000L))
    }

    @Test
    fun `a fixed interval ignores the reading phase`() {
        val fixed = profile.copy(refreshIntervalSeconds = 120)
        assertEquals(120_000L, RefreshCadence.nextDelayMs(fixed, fiveMin, nowMs = latest + 30_000L))
    }

    @Test
    fun `no readings poll after a minute`() {
        assertEquals(60_000L, RefreshCadence.nextDelayMs(profile, emptyList(), nowMs = 1_000L))
    }
}

