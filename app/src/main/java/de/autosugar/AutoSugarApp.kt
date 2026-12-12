package de.autosugar

import android.app.Application
import dagger.hilt.android.HiltAndroidApp
import de.autosugar.data.storage.RefreshIntervalMigration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltAndroidApp
class AutoSugarApp : Application() {

    @Inject lateinit var refreshIntervalMigration: RefreshIntervalMigration

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        appScope.launch { refreshIntervalMigration.run() }
    }
}
