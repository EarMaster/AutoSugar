package de.autosugar.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.autosugar.data.model.GlucoseUnit
import de.autosugar.data.model.NightscoutProfile
import de.autosugar.data.model.ProfileIcon
import de.autosugar.data.model.RefreshCadence
import de.autosugar.data.repository.NightscoutRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface ProfileEditUiState {
    data object Idle : ProfileEditUiState
    data object Loading : ProfileEditUiState
    /** Carries structured data so the UI layer can render a localized message. */
    data class TestSuccess(val value: String, val unit: GlucoseUnit) : ProfileEditUiState
    data class Error(val message: String) : ProfileEditUiState
    data object Saved : ProfileEditUiState
    data object Deleted : ProfileEditUiState
}

@HiltViewModel
class ProfileEditViewModel @Inject constructor(
    private val repository: NightscoutRepository,
) : ViewModel() {

    var displayName = MutableStateFlow("")
    var baseUrl = MutableStateFlow("")
    var apiToken = MutableStateFlow("")
    var unit = MutableStateFlow(GlucoseUnit.MG_DL)
    var icon = MutableStateFlow(ProfileIcon.PERSON)
    var alertsEnabled = MutableStateFlow(false)

    /** `null` = Automatic; otherwise a fixed interval in seconds. */
    var refreshIntervalSeconds = MutableStateFlow<Int?>(null)

    private val _detectedIntervalSeconds = MutableStateFlow<Int?>(null)
    /** What automatic detection found for the loaded profile, shown next to the Automatic option. */
    val detectedIntervalSeconds: StateFlow<Int?> = _detectedIntervalSeconds.asStateFlow()

    private var editingId: String? = null

    // Not editable here — the source on/off switch lives in the profile list — but it has to be
    // carried through a save, or editing a disabled profile would silently switch it back on.
    private var editingEnabled: Boolean = true

    private val _uiState = MutableStateFlow<ProfileEditUiState>(ProfileEditUiState.Idle)
    val uiState: StateFlow<ProfileEditUiState> = _uiState.asStateFlow()

    private val _tokenOverpowered = MutableStateFlow(false)
    val tokenOverpowered: StateFlow<Boolean> = _tokenOverpowered.asStateFlow()

    /**
     * True when the tested Nightscout instance reports no glucose thresholds. AutoSugar notifies
     * only on bounds that instance defines, so in that case enabling alerts here can never produce
     * anything — which the user has to be told rather than left to discover by silence.
     */
    private val _thresholdsMissing = MutableStateFlow(false)
    val thresholdsMissing: StateFlow<Boolean> = _thresholdsMissing.asStateFlow()

    fun loadProfile(profileId: String) {
        viewModelScope.launch {
            val profile = repository.profilesFlow.first().find { it.id == profileId } ?: return@launch
            editingId = profile.id
            displayName.value = profile.displayName
            baseUrl.value = profile.baseUrl
            apiToken.value = profile.apiToken
            unit.value = profile.unit
            icon.value = profile.icon
            editingEnabled = profile.enabled
            alertsEnabled.value = profile.alertsEnabled
            refreshIntervalSeconds.value = profile.refreshIntervalSeconds
            repository.getHistory(profile.id, count = RefreshCadence.SAMPLE_SIZE).onSuccess { history ->
                _detectedIntervalSeconds.value = RefreshCadence.detectSeconds(history.map { it.dateMs })
            }
        }
    }

    fun testConnection() {
        _uiState.value = ProfileEditUiState.Loading
        _tokenOverpowered.value = false
        _thresholdsMissing.value = false
        val tempProfile = buildProfile()
        viewModelScope.launch {
            repository.testConnection(tempProfile)
                .onSuccess { entry ->
                    _tokenOverpowered.value = runCatching {
                        repository.hasElevatedPermissions(tempProfile)
                    }.getOrDefault(false)
                    // Only treat it as missing on a successful read; a failed status call says
                    // nothing about whether thresholds are configured.
                    _thresholdsMissing.value = repository.getThresholdsFor(tempProfile)
                        .map { !it.canNotify }
                        .getOrDefault(false)
                    _uiState.value = ProfileEditUiState.TestSuccess(
                        value = entry.displayValue(tempProfile.unit),
                        unit = tempProfile.unit,
                    )
                }
                .onFailure { e ->
                    _uiState.value = ProfileEditUiState.Error(e.message ?: "Unknown error")
                }
        }
    }

    fun save() {
        _uiState.value = ProfileEditUiState.Loading
        viewModelScope.launch {
            repository.saveProfile(buildProfile())
            _uiState.value = ProfileEditUiState.Saved
        }
    }

    fun delete() {
        val id = editingId ?: return
        viewModelScope.launch {
            repository.deleteProfile(id)
            _uiState.value = ProfileEditUiState.Deleted
        }
    }

    fun clearState() {
        _uiState.value = ProfileEditUiState.Idle
    }

    private fun buildProfile() = NightscoutProfile(
        id = editingId ?: java.util.UUID.randomUUID().toString(),
        displayName = displayName.value.trim(),
        baseUrl = baseUrl.value.trim(),
        apiToken = apiToken.value.trim(),
        unit = unit.value,
        icon = icon.value,
        enabled = editingEnabled,
        alertsEnabled = alertsEnabled.value,
        refreshIntervalSeconds = refreshIntervalSeconds.value,
    )
}
