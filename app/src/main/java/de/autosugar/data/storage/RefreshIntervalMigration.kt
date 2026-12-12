package de.autosugar.data.storage

import de.autosugar.data.model.NightscoutProfile
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Carries the old app-wide refresh interval into the per-profile field.
 *
 * Users who never touched the setting (the 60 s default, or nothing stored) get *Automatic* on
 * every profile; users who changed it keep exactly what they chose, as a fixed value on every
 * profile that has none yet, so nobody who deliberately intervened is switched over unasked.
 */
fun migrateRefreshInterval(profiles: List<NightscoutProfile>, legacySeconds: Int?): List<NightscoutProfile> {
    if (legacySeconds == null || legacySeconds == AppPreferencesDataStore.DEFAULT_REFRESH_SECONDS) return profiles
    return profiles.map { if (it.refreshIntervalSeconds == null) it.copy(refreshIntervalSeconds = legacySeconds) else it }
}

@Singleton
class RefreshIntervalMigration @Inject constructor(
    private val profileStore: ProfileDataStore,
    private val appPrefs: AppPreferencesDataStore,
) {
    /** Idempotent: once the legacy key is gone there is nothing left to migrate. */
    suspend fun run() {
        val legacy = appPrefs.legacyRefreshIntervalSeconds() ?: return
        profileStore.update { profiles -> migrateRefreshInterval(profiles, legacy) }
        appPrefs.clearLegacyRefreshInterval()
    }
}
