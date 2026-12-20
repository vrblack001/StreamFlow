package dev.streamflow.android.ui.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.streamflow.android.R
import dev.streamflow.android.data.model.AppUpdateInfo
import dev.streamflow.android.data.model.AppUpdateState
import dev.streamflow.android.data.model.StreamItem
import dev.streamflow.android.data.repository.VideoRepository
import dev.streamflow.android.utils.AppUpdateManager
import dev.streamflow.android.utils.PreferencesManager
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import javax.inject.Inject

data class TabFeedState(
    val videos: List<StreamItem> = emptyList(),
    val isLoading: Boolean = true,
    val error: String? = null
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: VideoRepository,
    private val prefs: PreferencesManager,
    private val updateManager: AppUpdateManager
) : ViewModel() {

    private val _tabs = MutableStateFlow<Map<Int, TabFeedState>>(emptyMap())
    val tabs: StateFlow<Map<Int, TabFeedState>> = _tabs.asStateFlow()

    val updateState: StateFlow<AppUpdateState> = updateManager.state

    init {
        viewModelScope.launch {
            val autoCheck = prefs.autoCheckUpdates.first()
            updateManager.checkForUpdatesIfNeeded(autoCheck)
        }
    }

    fun startUpdateDownload(info: AppUpdateInfo) {
        viewModelScope.launch { updateManager.downloadAndInstall(info) }
    }

    fun retryInstall() = updateManager.retryInstallIfPermitted()
    fun dismissUpdateBanner() = updateManager.dismiss()

    fun loadTab(pageIndex: Int, categoryQuery: String, forceRefresh: Boolean = false) {
        val current = _tabs.value[pageIndex]
        if (!forceRefresh && current != null && !current.isLoading && current.videos.isNotEmpty()) {
            return
        }

        viewModelScope.launch {
            _tabs.update { it + (pageIndex to TabFeedState(isLoading = true)) }
            val result = if (categoryQuery.isBlank()) {
                val region = prefs.trendingRegion.first()
                repository.getTrending(region)
            } else {
                repository.search(query = categoryQuery, filter = "videos").map { it.items }
            }

            result
                .onSuccess { videos ->
                    _tabs.update { it + (pageIndex to TabFeedState(videos = videos, isLoading = false)) }
                }
                .onFailure { e ->
                    _tabs.update {
                        it + (pageIndex to TabFeedState(isLoading = false, error = buildUserFriendlyError(e)))
                    }
                }
        }
    }

    private fun buildUserFriendlyError(e: Throwable): String {
        val msg = e.message.orEmpty()
        return when {
            msg.contains("429") || msg.contains("403") -> context.getString(R.string.error_rate_limited)
            msg.contains("timeout", ignoreCase = true) -> context.getString(R.string.error_timeout)
            else -> context.getString(R.string.error_load_content_generic)
        }
    }
}
