package de.autosugar.data.storage

import de.autosugar.data.model.NightscoutProfile
import org.junit.Assert.assertEquals
import org.junit.Test

class RefreshIntervalMigrationTest {

    private val a = NightscoutProfile(id = "a", displayName = "A", baseUrl = "https://a.test", apiToken = "")
    private val b = a.copy(id = "b", displayName = "B")

    @Test
    fun `default 60 keeps everything automatic`() {
        assertEquals(listOf(a, b), migrateRefreshInterval(listOf(a, b), legacySeconds = 60))
    }

    @Test
    fun `no stored value keeps everything automatic`() {
        assertEquals(listOf(a, b), migrateRefreshInterval(listOf(a, b), legacySeconds = null))
    }

    @Test
    fun `a changed value becomes fixed on every profile`() {
        val result = migrateRefreshInterval(listOf(a, b), legacySeconds = 120)
        assertEquals(listOf(120, 120), result.map { it.refreshIntervalSeconds })
    }

    @Test
    fun `a profile that already has a fixed value keeps it`() {
        val result = migrateRefreshInterval(listOf(a.copy(refreshIntervalSeconds = 30), b), legacySeconds = 300)
        assertEquals(listOf(30, 300), result.map { it.refreshIntervalSeconds })
    }
}
