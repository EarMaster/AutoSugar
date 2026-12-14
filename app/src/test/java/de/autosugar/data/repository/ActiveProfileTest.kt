package de.autosugar.data.repository

import de.autosugar.data.model.GlucoseUnit
import de.autosugar.data.model.NightscoutProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ActiveProfileTest {

    private val a = NightscoutProfile(
        id = "a", displayName = "A", baseUrl = "https://a.ns.io",
        apiToken = "", unit = GlucoseUnit.MG_DL, alertsEnabled = false,
    )
    private val b = a.copy(id = "b", displayName = "B", baseUrl = "https://b.ns.io")

    @Test
    fun `returns the profile with the given id`() {
        assertEquals(b, pickActiveProfile(listOf(a, b), "b"))
    }

    @Test
    fun `falls back to the first profile when the id is null`() {
        assertEquals(a, pickActiveProfile(listOf(a, b), null))
    }

    @Test
    fun `falls back to the first profile when the id is unknown`() {
        assertEquals(a, pickActiveProfile(listOf(a, b), "gone"))
    }

    @Test
    fun `returns null without profiles`() {
        assertNull(pickActiveProfile(emptyList(), "a"))
    }
}
