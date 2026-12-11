package de.autosugar.widget

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.widgetSnapshotDataStore: DataStore<Preferences> by preferencesDataStore(name = "widget_snapshot")

private val SNAPSHOT_KEY = stringPreferencesKey("snapshot_json")

/** Persists the widget's [WidgetSnapshot] so it survives process death and reboots. */
@Singleton
class WidgetSnapshotStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val serializer: WidgetSnapshotSerializer,
) {
    val snapshot: Flow<WidgetSnapshot?> = context.widgetSnapshotDataStore.data
        .map { prefs -> prefs[SNAPSHOT_KEY]?.let(serializer::fromJson) }

    suspend fun save(s: WidgetSnapshot) {
        context.widgetSnapshotDataStore.edit { it[SNAPSHOT_KEY] = serializer.toJson(s) }
    }

    suspend fun clear() {
        context.widgetSnapshotDataStore.edit { it.remove(SNAPSHOT_KEY) }
    }
}
