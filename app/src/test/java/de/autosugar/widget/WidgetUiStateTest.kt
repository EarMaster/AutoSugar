package de.autosugar.widget

import de.autosugar.data.model.GlucoseEntry
import de.autosugar.data.model.GlucoseThresholds
import de.autosugar.data.model.GlucoseUnit
import de.autosugar.data.model.ProfileIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetUiStateTest {

    private val now = 100_000_000L
    private val minute = 60_000L

    private fun snapshot(ageMs: Long = 2 * minute, unit: GlucoseUnit = GlucoseUnit.MG_DL, sgv: Double = 142.0, delta: Double? = 3.0) =
        GlucoseEntry(sgv = sgv, direction = "Flat", dateIso = "", delta = delta, dateMs = now - ageMs).let { e ->
            WidgetSnapshot(
                profileId = "p", displayName = "Papa", icon = ProfileIcon.MAN, unit = unit,
                latest = e, history = listOf(e),
                thresholds = GlucoseThresholds(bgLow = 70, bgTargetBottom = 70, bgTargetTop = 180, bgHigh = 180),
                fetchedAtMs = now,
            )
        }

    @Test
    fun `no enabled profiles shows not set up`() {
        assertEquals(WidgetUiState.NotSetUp, widgetUiState(snapshot(), emptySet(), monitoringRunning = true, nowMs = now))
    }

    @Test
    fun `snapshot of a deleted or disabled profile is not shown`() {
        assertEquals(WidgetUiState.Loading, widgetUiState(snapshot(), setOf("other"), monitoringRunning = true, nowMs = now))
    }

    @Test
    fun `fresh reading is not stale`() {
        val s = widgetUiState(snapshot(), setOf("p"), monitoringRunning = true, nowMs = now) as WidgetUiState.Reading
        assertFalse(s.stale)
        assertEquals(2, s.ageMinutes)
        assertEquals("142", s.value)
        assertEquals("+3", s.delta)
        assertEquals("Papa", s.name)
    }

    @Test
    fun `reading older than 12 minutes is stale`() {
        val s = widgetUiState(snapshot(ageMs = 13 * minute), setOf("p"), true, now) as WidgetUiState.Reading
        assertTrue(s.stale)
    }

    @Test
    fun `reading stays visible while the source is down`() {
        val s = widgetUiState(snapshot(ageMs = 40 * minute), setOf("p"), true, now) as WidgetUiState.Reading
        assertTrue(s.stale)
        assertEquals("142", s.value)
        assertEquals(40, s.ageMinutes)
    }

    @Test
    fun `service down marks tap to start but keeps the last value`() {
        val s = widgetUiState(snapshot(), setOf("p"), monitoringRunning = false, nowMs = now) as WidgetUiState.Reading
        assertTrue(s.tapToStart)
        assertEquals("142", s.value)
    }

    @Test
    fun `no snapshot and service down asks to tap`() {
        assertEquals(WidgetUiState.TapToStartNoData, widgetUiState(null, setOf("p"), false, now))
    }

    @Test
    fun `no snapshot while running shows loading`() {
        assertEquals(WidgetUiState.Loading, widgetUiState(null, setOf("p"), true, now))
    }

    @Test
    fun `mmol profile formats value and delta in mmol`() {
        val s = widgetUiState(snapshot(unit = GlucoseUnit.MMOL_L, sgv = 180.0, delta = 18.0), setOf("p"), true, now)
            as WidgetUiState.Reading
        assertEquals("10.0", s.value)
        assertEquals("+1.0", s.delta)
    }
}
