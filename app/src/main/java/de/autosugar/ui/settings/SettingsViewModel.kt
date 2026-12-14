package de.autosugar.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.autosugar.data.model.NightscoutProfile
import de.autosugar.data.repository.NightscoutRepository
import de.autosugar.data.repository.pickActiveProfile
import de.autosugar.data.storage.AppPreferencesDataStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val repository: NightscoutRepository,
    private val appPrefs: AppPreferencesDataStore,
) : ViewModel() {

    val profiles: StateFlow<List<NightscoutProfile>> = repository.profilesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val autoStartWithAndroidAuto: StateFlow<Boolean> = appPrefs.autoStartWithAndroidAuto
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /**
     * What the *Active source* row offers: the enabled profiles and the one the car and the widget
     * use. `null` with fewer than two enabled profiles, when there is nothing to choose.
     */
    val activeProfileChoice: StateFlow<ActiveProfileChoice?> = combine(
        repository.enabledProfilesFlow,
        repository.activeProfileId,
        appPrefs.activeProfileId,
    ) { enabled, inMemory, stored ->
        // In-memory first, as in NightscoutRepository.resolveActiveProfile: it is the newest.
        if (enabled.size < 2) null
        else pickActiveProfile(enabled, inMemory ?: stored)?.let { ActiveProfileChoice(enabled, it) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Makes [id] the active profile for the car, the widget and the monitor. */
    fun setActiveProfile(id: String): Job =
        viewModelScope.launch { repository.setActiveProfile(id) }

    /** Persists *Start automatically when Android Auto connects*; the returned job completes once stored. */
    fun setAutoStartWithAndroidAuto(enabled: Boolean): Job =
        viewModelScope.launch { appPrefs.setAutoStartWithAndroidAuto(enabled) }

    /** Shows or hides a source in the car. Alerts are a separate switch, on the edit screen. */
    fun setProfileEnabled(id: String, enabled: Boolean) {
        viewModelScope.launch { repository.setProfileEnabled(id, enabled) }
    }

    fun saveOrder(ordered: List<NightscoutProfile>) {
        viewModelScope.launch { repository.saveAll(ordered) }
    }
}

/** The enabled profiles to choose from, and the [active] one among them. */
data class ActiveProfileChoice(val options: List<NightscoutProfile>, val active: NightscoutProfile)
