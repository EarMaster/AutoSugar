package de.autosugar.car

import de.autosugar.data.model.GlucoseUnit
import de.autosugar.data.model.NightscoutProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ProfileFollowTest {

    private val a = NightscoutProfile(
        id = "a", displayName = "A", baseUrl = "https://a.ns.io",
        apiToken = "", unit = GlucoseUnit.MG_DL, alertsEnabled = false,
    )
    private val b = a.copy(id = "b", displayName = "B", baseUrl = "https://b.ns.io")

    @Test
    fun `returns the new id for another profile the car has`() {
        assertEquals("b", externalSwitchTarget("b", "a", listOf(a, b)))
    }

    @Test
    fun `returns null for the profile already shown`() {
        assertNull(externalSwitchTarget("a", "a", listOf(a, b)))
    }

    @Test
    fun `returns null for a profile the car does not have`() {
        assertNull(externalSwitchTarget("c", "a", listOf(a, b)))
    }

    @Test
    fun `returns null when no profile is active`() {
        assertNull(externalSwitchTarget(null, "a", listOf(a, b)))
    }
}
