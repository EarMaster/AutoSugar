package de.autosugar.data.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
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
private val AUTO_START_KEY = booleanPreferencesKey("auto_start_with_android_auto")

@Singleton
class AppPreferencesDataStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    companion object {
        const val DEFAULT_REFRESH_SECONDS = 60
    }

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

    /**
     * *Start automatically when Android Auto connects.* Only matters without a widget: it keeps
     * the monitor running so it notices the car connecting. Off by default.
     */
    val autoStartWithAndroidAuto: Flow<Boolean> = context.appPrefsDataStore.data
        .map { prefs -> prefs[AUTO_START_KEY] ?: false }

    suspend fun setAutoStartWithAndroidAuto(enabled: Boolean) {
        context.appPrefsDataStore.edit { prefs -> prefs[AUTO_START_KEY] = enabled }
    }

    /** The raw app-wide interval from before per-profile intervals, or `null` if none is stored. */
    suspend fun legacyRefreshIntervalSeconds(): Int? =
        context.appPrefsDataStore.data.first()[REFRESH_INTERVAL_KEY]

    suspend fun clearLegacyRefreshInterval() {
        context.appPrefsDataStore.edit { prefs -> prefs.remove(REFRESH_INTERVAL_KEY) }
    }

}
