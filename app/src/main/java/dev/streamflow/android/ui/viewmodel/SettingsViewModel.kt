package dev.streamflow.android.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.streamflow.android.data.local.dao.BlockedChannelDao
import dev.streamflow.android.data.local.dao.SearchHistoryDao
import dev.streamflow.android.data.local.dao.WatchHistoryDao
import dev.streamflow.android.data.local.entity.BlockedChannelEntity
import dev.streamflow.android.utils.AppUpdateManager
import dev.streamflow.android.utils.AppUpdateUiState
import dev.streamflow.android.utils.PreferencesManager
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SettingsPrefs(
    val sourceMode: String = PreferencesManager.DEFAULT_SOURCE_MODE,
    val pipedUrl: String = PreferencesManager.DEFAULT_PIPED_URL,
    val sponsorBlock: Boolean = false,
    val sponsorAutoSkip: Boolean = true,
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
    val blockWomenContent: Boolean = false,
    val blockMusicContent: Boolean = false,
    val blockedKeywords: String = "",
    val dubbingServerUrl: String = "",
    val dubbingTargetLang: String = "ar",
    val defaultQuality: String = "auto",
    val playbackSpeed: Float = 1.0f,
    val trendingRegion: String = "SA",
    val autoCheckUpdates: Boolean = true,
    val username: String? = null
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val prefsManager: PreferencesManager,
    private val watchHistoryDao: WatchHistoryDao,
    private val searchHistoryDao: SearchHistoryDao,
    private val blockedChannelDao: BlockedChannelDao,
    private val updateManager: AppUpdateManager
) : ViewModel() {

    private val _urlValidationError = MutableStateFlow(false)
    val urlValidationError: StateFlow<Boolean> = _urlValidationError.asStateFlow()

    val updateState: StateFlow<AppUpdateUiState> = updateManager.state

    val blockedChannels: StateFlow<List<BlockedChannelEntity>> =
        blockedChannelDao.getAllBlockedChannels()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val prefs: StateFlow<SettingsPrefs> = combine(
        listOf(
            prefsManager.sourceMode,
            prefsManager.pipedInstanceUrl,
            prefsManager.sponsorBlockEnabled,
            prefsManager.sponsorAutoSkip,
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
            prefsManager.blockWomenContent,
            prefsManager.blockMusicContent,
            prefsManager.blockedKeywords,
            prefsManager.dubbingServerUrl,
            prefsManager.dubbingTargetLang,
            prefsManager.defaultQuality,
            prefsManager.playbackSpeed,
            prefsManager.trendingRegion,
            prefsManager.autoCheckUpdates,
            prefsManager.username,
            prefsManager.pipedTokenInstance
        )
    ) { values ->
        SettingsPrefs(
            sourceMode         = values[0] as String,
            pipedUrl           = values[1] as String,
            sponsorBlock       = values[2] as Boolean,
            sponsorAutoSkip    = values[3] as Boolean,
            ryd                = values[4] as Boolean,
            deArrow            = values[5] as Boolean,
            autoPlay           = values[6] as Boolean,
            backgroundPlay     = values[7] as Boolean,
            pip                = values[8] as Boolean,
            gesturesEnabled    = values[9] as Boolean,
            dynamicColor       = values[10] as Boolean,
            themeMode          = values[11] as String,
            language           = values[12] as String,
            hideShorts         = values[13] as Boolean,
            safeContentFilter  = values[14] as Boolean,
            blockWomenContent  = values[15] as Boolean,
            blockMusicContent  = values[16] as Boolean,
            blockedKeywords    = values[17] as String,
            dubbingServerUrl   = values[18] as String,
            dubbingTargetLang  = values[19] as String,
            defaultQuality     = values[20] as String,
            playbackSpeed      = values[21] as Float,
            trendingRegion     = values[22] as String,
            autoCheckUpdates   = values[23] as Boolean,
            username           = (values[24] as String?)?.takeIf {
                it.isNotBlank() &&
                    (values[25] as String).isNotBlank() &&
                    (values[25] as String) == (values[1] as String)
            }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsPrefs())

    fun setSourceMode(mode: String) = viewModelScope.launch { prefsManager.setSourceMode(mode) }
    fun setSponsorBlock(v: Boolean) = viewModelScope.launch { prefsManager.setSponsorBlockEnabled(v) }
    fun setSponsorAutoSkip(v: Boolean) = viewModelScope.launch { prefsManager.setSponsorAutoSkip(v) }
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
    fun setBlockWomenContent(v: Boolean) = viewModelScope.launch { prefsManager.setBlockWomenContent(v) }
    fun setBlockMusicContent(v: Boolean) = viewModelScope.launch { prefsManager.setBlockMusicContent(v) }
    fun setDubbingTargetLang(lang: String) = viewModelScope.launch { prefsManager.setDubbingTargetLang(lang) }
    fun setDefaultQuality(quality: String) = viewModelScope.launch { prefsManager.setDefaultQuality(quality) }
    fun setPlaybackSpeed(speed: Float) = viewModelScope.launch { prefsManager.setPlaybackSpeed(speed) }
    fun setTrendingRegion(region: String) = viewModelScope.launch { prefsManager.setTrendingRegion(region) }
    fun setAutoCheckUpdates(v: Boolean) = viewModelScope.launch { prefsManager.setAutoCheckUpdates(v) }

    fun checkForUpdatesNow() = viewModelScope.launch { updateManager.checkForUpdate(silentIfUpToDate = false) }
    fun downloadAndInstallUpdate() = viewModelScope.launch { updateManager.downloadAndInstall() }
    fun retryInstallUpdate() = updateManager.retryInstallIfDownloaded()
    fun dismissUpdatePrompt() = updateManager.dismissPrompt()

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
    fun unblockChannel(channelId: String) = viewModelScope.launch {
        blockedChannelDao.unblockChannel(channelId)
    }
    fun clearUrlError() { _urlValidationError.value = false }
}
