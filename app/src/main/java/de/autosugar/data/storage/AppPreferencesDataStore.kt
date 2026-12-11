package de.autosugar.data.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.appPrefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "app_prefs")

private val REFRESH_INTERVAL_KEY = intPreferencesKey("refresh_interval_seconds")
private val ACTIVE_PROFILE_ID_KEY = stringPreferencesKey("active_profile_id")

@Singleton
class AppPreferencesDataStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    companion object {
        /** Lowest allowed refresh interval; guards against a tight, server-hammering fetch loop. */
        const val MIN_REFRESH_SECONDS = 30
        const val DEFAULT_REFRESH_SECONDS = 60
    }

    val refreshIntervalSeconds: Flow<Int> = context.appPrefsDataStore.data
        .map { prefs -> (prefs[REFRESH_INTERVAL_KEY] ?: DEFAULT_REFRESH_SECONDS).coerceAtLeast(MIN_REFRESH_SECONDS) }

    /**
     * The profile last selected in the car. Persisted so the widget and the monitor can show the
     * same profile after the process has died; `null` until one was ever selected.
     */
    val activeProfileId: Flow<String?> = context.appPrefsDataStore.data
        .map { prefs -> prefs[ACTIVE_PROFILE_ID_KEY] }

    suspend fun setActiveProfileId(id: String?) {
        context.appPrefsDataStore.edit { prefs ->
            if (id == null) prefs.remove(ACTIVE_PROFILE_ID_KEY) else prefs[ACTIVE_PROFILE_ID_KEY] = id
        }
    }

    /** The raw app-wide interval from before per-profile intervals, or `null` if none is stored. */
    suspend fun legacyRefreshIntervalSeconds(): Int? =
        context.appPrefsDataStore.data.first()[REFRESH_INTERVAL_KEY]

    suspend fun clearLegacyRefreshInterval() {
        context.appPrefsDataStore.edit { prefs -> prefs.remove(REFRESH_INTERVAL_KEY) }
    }

    suspend fun setRefreshInterval(seconds: Int) {
        context.appPrefsDataStore.edit { prefs ->
            prefs[REFRESH_INTERVAL_KEY] = seconds.coerceAtLeast(MIN_REFRESH_SECONDS)
        }
    }
}
