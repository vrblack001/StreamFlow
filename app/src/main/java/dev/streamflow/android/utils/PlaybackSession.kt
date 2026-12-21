package dev.streamflow.android.utils

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lightweight bridge between the active player and the Activity so
 * Picture-in-Picture and background-play behaviour follow live state
 * without tying MainActivity to a navigation-scoped ViewModel.
 */
@Singleton
class PlaybackSession @Inject constructor() {
    @Volatile
    var isPlaying: Boolean = false

    @Volatile
    var pipEnabled: Boolean = true

    private val _inPipMode = MutableStateFlow(false)
    val inPipMode: StateFlow<Boolean> = _inPipMode.asStateFlow()

    fun setInPipMode(value: Boolean) {
        _inPipMode.value = value
    }

    companion object {
        /** Set by the active PlayerViewModel so the notification's Stop action pauses playback. */
        @Volatile
        var onExternalStop: (() -> Unit)? = null

        fun requestExternalStop() {
            onExternalStop?.invoke()
        }
    }
}
