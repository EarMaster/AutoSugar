package de.autosugar.widget

import de.autosugar.data.model.GlucoseEntry
import de.autosugar.data.model.GlucoseThresholds
import de.autosugar.data.model.GlucoseUnit
import de.autosugar.data.model.ProfileIcon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetSnapshotSerializerTest {

    private val serializer = WidgetSnapshotSerializer()

    private val entry = GlucoseEntry(sgv = 142.0, direction = "Flat", dateIso = "2026-12-11T10:00:00Z", delta = 3.0, dateMs = 5_000L)

    private val snapshot = WidgetSnapshot(
        profileId = "p",
        displayName = "Papa",
        icon = ProfileIcon.MAN,
        unit = GlucoseUnit.MMOL_L,
        latest = entry,
        history = listOf(entry.copy(sgv = 139.0, delta = null, dateMs = 4_000L), entry),
        thresholds = GlucoseThresholds(bgLow = 70, bgTargetBottom = 80, bgTargetTop = 160, bgHigh = 180, alertLow = 70, alertHigh = null),
        fetchedAtMs = 6_000L,
    )

    @Test
    fun `round-trip preserves every field`() {
        assertEquals(snapshot, serializer.fromJson(serializer.toJson(snapshot)))
    }

    @Test
    fun `unknown icon falls back to PERSON`() {
        val json = serializer.toJson(snapshot).replace("\"MAN\"", "\"UNICORN\"")
        assertEquals(ProfileIcon.PERSON, serializer.fromJson(json)?.icon)
    }

    @Test
    fun `corrupt json yields null`() {
        assertNull(serializer.fromJson("{not json"))
    }
}
