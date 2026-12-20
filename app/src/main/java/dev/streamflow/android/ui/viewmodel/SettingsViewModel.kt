package dev.streamflow.android.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.streamflow.android.data.local.dao.SearchHistoryDao
import dev.streamflow.android.data.local.dao.WatchHistoryDao
import dev.streamflow.android.data.model.AppUpdateInfo
import dev.streamflow.android.data.model.AppUpdateState
import dev.streamflow.android.utils.AppUpdateManager
import dev.streamflow.android.utils.PreferencesManager
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsPrefs(
    val sourceMode: String = PreferencesManager.DEFAULT_SOURCE_MODE,
    val pipedUrl: String = PreferencesManager.DEFAULT_PIPED_URL,
    val disableProxy: Boolean = false,
    val sponsorBlock: Boolean = false,
    val ryd: Boolean = true,
    val deArrow: Boolean = false,
    val autoPlay: Boolean = true,
    val backgroundPlay: Boolean = true,
    val pip: Boolean = true,
    val gesturesEnabled: Boolean = true,
    val dynamicColor: Boolean = false,
    val themeMode: String = PreferencesManager.DEFAULT_THEME_MODE,
    val language: String = "system",
    val hideShorts: Boolean = true,
    val safeContentFilter: Boolean = true,
    val blockedKeywords: String = "",
    val dubbingServerUrl: String = "",
    val dubbingTargetLang: String = "ar",
    val autoCheckUpdates: Boolean = true
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val prefsManager: PreferencesManager,
    private val watchHistoryDao: WatchHistoryDao,
    private val searchHistoryDao: SearchHistoryDao,
    private val updateManager: AppUpdateManager
) : ViewModel() {

    private val _urlValidationError = MutableStateFlow(false)
    val urlValidationError: StateFlow<Boolean> = _urlValidationError.asStateFlow()

    val updateState: StateFlow<AppUpdateState> = updateManager.state

    val prefs: StateFlow<SettingsPrefs> = combine(
        listOf(
            prefsManager.sourceMode,
            prefsManager.pipedInstanceUrl,
            prefsManager.disablePipedProxy,
            prefsManager.sponsorBlockEnabled,
            prefsManager.rydEnabled,
            prefsManager.deArrowEnabled,
            prefsManager.autoPlay,
            prefsManager.backgroundPlay,
            prefsManager.pipEnabled,
            prefsManager.gesturesEnabled,
            prefsManager.dynamicColor,
            prefsManager.themeMode,
            prefsManager.language,
            prefsManager.hideShorts,
            prefsManager.safeContentFilter,
            prefsManager.blockedKeywords,
            prefsManager.dubbingServerUrl,
            prefsManager.dubbingTargetLang,
            prefsManager.autoCheckUpdates
        )
    ) { values ->
        SettingsPrefs(
            sourceMode        = values[0] as String,
            pipedUrl          = values[1] as String,
            disableProxy      = values[2] as Boolean,
            sponsorBlock      = values[3] as Boolean,
            ryd               = values[4] as Boolean,
            deArrow           = values[5] as Boolean,
            autoPlay          = values[6] as Boolean,
            backgroundPlay    = values[7] as Boolean,
            pip               = values[8] as Boolean,
            gesturesEnabled   = values[9] as Boolean,
            dynamicColor      = values[10] as Boolean,
            themeMode         = values[11] as String,
            language          = values[12] as String,
            hideShorts        = values[13] as Boolean,
            safeContentFilter = values[14] as Boolean,
            blockedKeywords   = values[15] as String,
            dubbingServerUrl  = values[16] as String,
            dubbingTargetLang = values[17] as String,
            autoCheckUpdates  = values[18] as Boolean
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsPrefs())

    fun setSourceMode(mode: String) = viewModelScope.launch { prefsManager.setSourceMode(mode) }
    fun setDisableProxy(v: Boolean) = viewModelScope.launch { prefsManager.setDisablePipedProxy(v) }
    fun setSponsorBlock(v: Boolean) = viewModelScope.launch { prefsManager.setSponsorBlockEnabled(v) }
    fun setRyd(v: Boolean) = viewModelScope.launch { prefsManager.setRydEnabled(v) }
    fun setDeArrow(v: Boolean) = viewModelScope.launch { prefsManager.setDeArrowEnabled(v) }
    fun setAutoPlay(v: Boolean) = viewModelScope.launch { prefsManager.setAutoPlay(v) }
    fun setBackgroundPlay(v: Boolean) = viewModelScope.launch { prefsManager.setBackgroundPlay(v) }
    fun setPip(v: Boolean) = viewModelScope.launch { prefsManager.setPipEnabled(v) }
    fun setGesturesEnabled(v: Boolean) = viewModelScope.launch { prefsManager.setGesturesEnabled(v) }
    fun setDynamicColor(v: Boolean) = viewModelScope.launch { prefsManager.setDynamicColor(v) }
    fun setThemeMode(mode: String) = viewModelScope.launch { prefsManager.setThemeMode(mode) }
    fun setLanguage(lang: String) = viewModelScope.launch { prefsManager.setLanguage(lang) }
    fun setHideShorts(v: Boolean) = viewModelScope.launch { prefsManager.setHideShorts(v) }
    fun setSafeContentFilter(v: Boolean) = viewModelScope.launch { prefsManager.setSafeContentFilter(v) }
    fun setDubbingTargetLang(lang: String) = viewModelScope.launch { prefsManager.setDubbingTargetLang(lang) }
    fun setAutoCheckUpdates(v: Boolean) = viewModelScope.launch { prefsManager.setAutoCheckUpdates(v) }

    fun checkForUpdates() {
        viewModelScope.launch { updateManager.checkForUpdates(silent = false) }
    }

    fun startUpdateDownload(info: AppUpdateInfo) {
        viewModelScope.launch { updateManager.downloadAndInstall(info) }
    }

    fun retryInstall() = updateManager.retryInstallIfPermitted()

    fun savePipedUrl(url: String, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val ok = prefsManager.setPipedInstanceUrl(url)
            _urlValidationError.value = !ok
            onResult(ok)
        }
    }

    fun saveAllSettings(
        pipedUrl: String,
        dubbingUrl: String,
        blockedKeywords: String,
        onResult: (Boolean) -> Unit
    ) {
        viewModelScope.launch {
            val pipedOk = prefsManager.setPipedInstanceUrl(pipedUrl)
            val dubOk = prefsManager.setDubbingServerUrl(dubbingUrl)
            prefsManager.setBlockedKeywords(blockedKeywords)
            val allOk = pipedOk && dubOk
            _urlValidationError.value = !allOk
            onResult(allOk)
        }
    }

    fun clearWatchHistory() = viewModelScope.launch { watchHistoryDao.clearAll() }
    fun clearSearchHistory() = viewModelScope.launch { searchHistoryDao.clearAll() }
    fun clearUrlError() { _urlValidationError.value = false }
}
