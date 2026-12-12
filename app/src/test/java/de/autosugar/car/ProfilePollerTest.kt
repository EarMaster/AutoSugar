package de.autosugar.car

import de.autosugar.data.model.GlucoseEntry
import de.autosugar.data.model.GlucoseThresholds
import de.autosugar.data.model.NightscoutProfile
import de.autosugar.data.repository.NightscoutRepository
import de.autosugar.widget.WidgetSnapshot
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ProfilePollerTest {

    private val repository = mockk<NightscoutRepository>()
    private val profile = NightscoutProfile(id = "p", displayName = "P", baseUrl = "https://p.test", apiToken = "", alertsEnabled = true)
    private val entry = GlucoseEntry(sgv = 120.0, direction = "Flat", dateIso = "", delta = 1.0, dateMs = 9_000L)
    private val thresholds = GlucoseThresholds(bgLow = 70, bgTargetBottom = 70, bgTargetTop = 180, bgHigh = 180, alertLow = 70, alertHigh = 180)

    private val saved = mutableListOf<WidgetSnapshot>()
    private var redraws = 0
    private val alerted = mutableListOf<String>()
    private var failSave = false

    private val poller = ProfilePoller(
        repository = repository,
        saveSnapshot = { if (failSave) throw IOException("disk full"); saved += it },
        refreshWidget = { redraws++ },
        checkAlerts = { p, _, _ -> alerted += p.id },
        now = { 10_000L },
    )

    private fun stubHistory() {
        coEvery { repository.getHistorySince(any(), any()) } returns Result.success(listOf(entry.copy(dateMs = 8_000L), entry))
        coEvery { repository.getHistory(any(), any()) } returns Result.success(listOf(entry))
    }

    @Test
    fun `a failed fetch still redraws the widget so it can turn stale`() = runTest {
        stubHistory()
        coEvery { repository.getCurrentEntry(any()) } returns Result.failure(IOException("offline"))
        coEvery { repository.getThresholds(any()) } returns Result.success(thresholds)

        assertNull(poller.pollOnce(profile, isWidgetProfile = true, alerts = false))
        assertEquals(1, redraws)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `a failed thresholds fetch still redraws the widget`() = runTest {
        stubHistory()
        coEvery { repository.getCurrentEntry(any()) } returns Result.success(entry)
        coEvery { repository.getThresholds(any()) } returns Result.failure(IOException("offline"))

        poller.pollOnce(profile, isWidgetProfile = true, alerts = false)
        assertEquals(1, redraws)
    }

    @Test
    fun `a successful fetch saves the snapshot and redraws`() = runTest {
        stubHistory()
        coEvery { repository.getCurrentEntry(any()) } returns Result.success(entry)
        coEvery { repository.getThresholds(any()) } returns Result.success(thresholds)

        val times = poller.pollOnce(profile, isWidgetProfile = true, alerts = false)
        assertEquals(listOf(8_000L, 9_000L), times)
        assertEquals(entry, saved.single().latest)
        assertEquals(1, redraws)
    }

    @Test
    fun `alerts are checked only when requested`() = runTest {
        stubHistory()
        coEvery { repository.getCurrentEntry(any()) } returns Result.success(entry)
        coEvery { repository.getThresholds(any()) } returns Result.success(thresholds)

        poller.pollOnce(profile, isWidgetProfile = false, alerts = false)
        assertTrue(alerted.isEmpty())
        poller.pollOnce(profile, isWidgetProfile = false, alerts = true)
        assertEquals(listOf("p"), alerted)
    }

    @Test
    fun `a profile that is not the widget's never redraws it`() = runTest {
        stubHistory()
        coEvery { repository.getCurrentEntry(any()) } returns Result.success(entry)
        coEvery { repository.getThresholds(any()) } returns Result.success(thresholds)

        poller.pollOnce(profile, isWidgetProfile = false, alerts = true)
        assertEquals(0, redraws)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `a failing snapshot write does not escape and still redraws`() = runTest {
        stubHistory()
        coEvery { repository.getCurrentEntry(any()) } returns Result.success(entry)
        coEvery { repository.getThresholds(any()) } returns Result.success(thresholds)
        failSave = true

        poller.pollOnce(profile, isWidgetProfile = true, alerts = false)
        assertEquals(1, redraws)
    }
}
