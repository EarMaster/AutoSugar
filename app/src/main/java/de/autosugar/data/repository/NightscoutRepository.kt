package de.autosugar.data.repository

import de.autosugar.data.model.GlucoseEntry
import de.autosugar.data.model.GlucoseThresholds
import de.autosugar.data.model.NightscoutProfile
import de.autosugar.data.network.NightscoutApiFactory
import de.autosugar.data.network.dto.EntryDto
import de.autosugar.data.storage.AppPreferencesDataStore
import de.autosugar.data.storage.ProfileDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

@Singleton
class NightscoutRepository @Inject constructor(
    private val dataStore: ProfileDataStore,
    private val apiFactory: NightscoutApiFactory,
    private val appPrefs: AppPreferencesDataStore,
) {
    /** Every configured profile, enabled or not. The phone-side settings UI edits this list. */
    val profilesFlow: Flow<List<NightscoutProfile>> = dataStore.profilesFlow

    /**
     * The profiles the car is allowed to see. Every car screen and the alert monitor read this
     * instead of [profilesFlow], so disabling a source on the phone removes it from the car
     * outright rather than leaving it selectable but inert.
     */
    val enabledProfilesFlow: Flow<List<NightscoutProfile>> =
        dataStore.profilesFlow.map { profiles -> profiles.filter { it.enabled } }

    private val _activeProfileId = MutableStateFlow<String?>(null)
    val activeProfileId: StateFlow<String?> = _activeProfileId.asStateFlow()

    /** Selects [id] as the active profile and persists it for the widget and the monitor. */
    suspend fun setActiveProfile(id: String) {
        _activeProfileId.value = id
        appPrefs.setActiveProfileId(id)
    }

    /**
     * The profile the widget and the monitor follow: the persisted active profile while it is
     * still enabled, otherwise the first enabled profile in the user's order, or `null` when no
     * profile is enabled at all.
     */
    suspend fun resolveActiveProfile(): NightscoutProfile? {
        val enabled = enabledProfilesFlow.first()
        // The in-memory id is the newest (a switch in this process); the persisted one covers a
        // process that has not seen a switch yet. Preferring persisted would follow the old
        // profile while the DataStore write is still pending.
        val id = _activeProfileId.value ?: appPrefs.activeProfileId.first()
        return enabled.find { it.id == id } ?: enabled.firstOrNull()
    }

    private suspend fun clearActiveProfile() {
        _activeProfileId.value = null
        appPrefs.setActiveProfileId(null)
    }

    suspend fun testConnection(profile: NightscoutProfile): Result<GlucoseEntry> = runCatching {
        val api = apiFactory.get(profile.baseUrl)
        val entries = api.getCurrentEntry(
            token = profile.apiToken.ifBlank { null },
            count = 2,
        )
        entries.toGlucoseEntry()
    }

    suspend fun getCurrentEntry(profileId: String): Result<GlucoseEntry> = runCatching {
        val profiles = dataStore.profilesFlow.first()
        val profile = profiles.find { it.id == profileId }
            ?: error("Profile $profileId not found")

        val api = apiFactory.get(profile.baseUrl)
        val entries = api.getCurrentEntry(
            token = profile.apiToken.ifBlank { null },
            count = 2,
        )
        entries.toGlucoseEntry()
    }

    /** Builds the latest [GlucoseEntry], ignoring non-sgv records (mbg/cal). */
    private fun List<EntryDto>.toGlucoseEntry(): GlucoseEntry {
        val sgvEntries = filter { it.sgv != null }
        val latest = sgvEntries.firstOrNull() ?: error("No entries returned")
        val previous = sgvEntries.getOrNull(1)
        val delta = previous?.let { latest.sgv!! - it.sgv!! }
        return GlucoseEntry(
            sgv = latest.sgv!!,
            direction = latest.direction ?: "NOT COMPUTABLE",
            dateIso = isoDate(latest.dateString, latest.date),
            delta = latest.delta ?: delta,
            dateMs = latest.date,
        )
    }

    /** dateIso is documented as ISO-8601; fall back to formatting the epoch ms, not its raw digits. */
    private fun isoDate(dateString: String?, dateMs: Long): String =
        dateString ?: java.time.Instant.ofEpochMilli(dateMs).toString()

    /** Reads the thresholds configured on a saved profile's Nightscout instance. */
    suspend fun getThresholds(profileId: String): Result<GlucoseThresholds> = runCatching {
        val profiles = dataStore.profilesFlow.first()
        val profile = profiles.find { it.id == profileId }
            ?: error("Profile $profileId not found")
        fetchThresholds(profile)
    }

    /**
     * Same as [getThresholds] for a profile that may not be saved yet, so the edit screen can
     * tell the user whether their Nightscout defines any thresholds before they rely on them.
     */
    suspend fun getThresholdsFor(profile: NightscoutProfile): Result<GlucoseThresholds> =
        runCatching { fetchThresholds(profile) }

    private suspend fun fetchThresholds(profile: NightscoutProfile): GlucoseThresholds {
        val api = apiFactory.get(profile.baseUrl)
        val t = api.getStatus(token = profile.apiToken.ifBlank { null }).settings?.thresholds
        val low = t?.bgLow?.roundToInt()
        val high = t?.bgHigh?.roundToInt()
        return GlucoseThresholds(
            // Display-only fallbacks: the graph still needs a scale and a band when Nightscout
            // defines none. They are deliberately not passed to alertLow/alertHigh below, so a
            // number AutoSugar picked can never be the reason someone gets notified.
            bgLow          = low                             ?: DISPLAY_LOW,
            bgTargetBottom = t?.bgTargetBottom?.roundToInt()  ?: DISPLAY_TARGET_BOTTOM,
            bgTargetTop    = t?.bgTargetTop?.roundToInt()     ?: DISPLAY_TARGET_TOP,
            bgHigh         = high                            ?: DISPLAY_HIGH,
            alertLow       = low,
            alertHigh      = high,
        )
    }

    suspend fun getHistory(profileId: String, count: Int = 24): Result<List<GlucoseEntry>> = runCatching {
        val profiles = dataStore.profilesFlow.first()
        val profile = profiles.find { it.id == profileId }
            ?: error("Profile $profileId not found")

        val api = apiFactory.get(profile.baseUrl)
        api.getEntries(token = profile.apiToken.ifBlank { null }, count = count)
            .filter { it.sgv != null }
            .map { dto ->
                GlucoseEntry(
                    sgv = dto.sgv!!,
                    direction = dto.direction ?: "NOT COMPUTABLE",
                    dateIso = isoDate(dto.dateString, dto.date),
                    delta = dto.delta,
                    dateMs = dto.date,
                )
            }
    }

    /** Readings from [sinceMs] on, sgv records only, oldest first — e.g. the widget's 3-hour graph. */
    suspend fun getHistorySince(profileId: String, sinceMs: Long): Result<List<GlucoseEntry>> = runCatching {
        val profiles = dataStore.profilesFlow.first()
        val profile = profiles.find { it.id == profileId }
            ?: error("Profile $profileId not found")

        val api = apiFactory.get(profile.baseUrl)
        api.getEntriesSince(token = profile.apiToken.ifBlank { null }, sinceMs = sinceMs, count = 400)
            .filter { it.sgv != null }
            .map { dto ->
                GlucoseEntry(
                    sgv = dto.sgv!!,
                    direction = dto.direction ?: "NOT COMPUTABLE",
                    dateIso = isoDate(dto.dateString, dto.date),
                    delta = dto.delta,
                    dateMs = dto.date,
                )
            }
            .sortedBy { it.dateMs }
    }

    /**
     * Returns true if the token grants more than read-only access.
     * Returns false for blank tokens (public instances) or when the server does not return
     * permission information (older Nightscout versions).
     */
    suspend fun hasElevatedPermissions(profile: NightscoutProfile): Boolean {
        if (profile.apiToken.isBlank()) return false
        val api = apiFactory.get(profile.baseUrl)
        val authorized = api.getStatus(token = profile.apiToken).authorized ?: return false
        return authorized.permissionGroups.flatten().any { grantsWrite(it) }
    }

    /**
     * True if a Shiro permission string grants anything beyond read. Format is
     * `domain:resource:action`; the action segment being absent (e.g. `*` or `api:*`) or
     * anything other than `read` means the token can write.
     */
    private fun grantsWrite(permission: String): Boolean {
        val action = permission.split(":").getOrNull(2) ?: return true
        return action != "read"
    }

    suspend fun saveProfile(profile: NightscoutProfile) {
        dataStore.update { profiles ->
            val idx = profiles.indexOfFirst { it.id == profile.id }
            if (idx >= 0) profiles.toMutableList().also { it[idx] = profile }
            else profiles + profile
        }
        // Invalidate cached API instance in case URL changed
        apiFactory.invalidate(profile.baseUrl)
    }

    suspend fun deleteProfile(id: String) {
        dataStore.update { profiles -> profiles.filter { it.id != id } }
        if (_activeProfileId.value == id) clearActiveProfile()
    }

    /** Atomically toggles the alerts flag for a single profile without clobbering concurrent edits. */
    suspend fun setAlertsEnabled(id: String, enabled: Boolean) {
        dataStore.update { profiles ->
            profiles.map { if (it.id == id) it.copy(alertsEnabled = enabled) else it }
        }
    }

    /** Atomically shows or hides a single profile in the car, leaving its configuration intact. */
    suspend fun setProfileEnabled(id: String, enabled: Boolean) {
        dataStore.update { profiles ->
            profiles.map { if (it.id == id) it.copy(enabled = enabled) else it }
        }
        // A source that just disappeared from the car must not stay the selected one.
        if (!enabled && _activeProfileId.value == id) clearActiveProfile()
    }

    suspend fun saveAll(profiles: List<NightscoutProfile>) {
        dataStore.save(profiles)
    }

    private companion object {
        // Used purely to render a graph when Nightscout defines no thresholds. Never notified on.
        const val DISPLAY_LOW = 70
        const val DISPLAY_TARGET_BOTTOM = 70
        const val DISPLAY_TARGET_TOP = 180
        const val DISPLAY_HIGH = 180
    }
}
