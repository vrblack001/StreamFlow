package dev.streamflow.android.ui.viewmodel

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.dash.DashMediaSource
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.streamflow.android.data.local.dao.WatchHistoryDao
import dev.streamflow.android.data.local.dao.SubscriptionDao
import dev.streamflow.android.data.local.dao.LocalPlaylistDao
import dev.streamflow.android.data.local.entity.WatchHistoryEntity
import dev.streamflow.android.data.local.entity.LocalSubscriptionEntity
import dev.streamflow.android.data.local.entity.LocalPlaylistEntity
import dev.streamflow.android.data.local.entity.LocalPlaylistVideoEntity
import dev.streamflow.android.data.model.*
import dev.streamflow.android.data.repository.VideoRepository
import dev.streamflow.android.utils.PreferencesManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import okhttp3.OkHttpClient
import javax.inject.Inject

data class PlayerUiState(
    val stream: StreamResponse? = null,
    val isLoading: Boolean = true,
    val error: String? = null,
    val dislikes: Long? = null,
    val displayTitle: String? = null,
    val showSponsorSkipBanner: Boolean = false,
    val currentSponsorCategory: String = "",
    val isSubscribed: Boolean = false,
    val comments: List<Comment> = emptyList(),
    val commentsNextPage: String? = null,
    val isLoadingComments: Boolean = false,
    val sponsorSegments: List<SponsorSegment> = emptyList(),
    val playlists: List<LocalPlaylistEntity> = emptyList(),
    val showPlaylistDialog: Boolean = false,
    val showQualityDialog: Boolean = false,
    val availableQualities: List<String> = emptyList(),
    val currentQuality: String = "Auto"
)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: VideoRepository,
    private val prefs: PreferencesManager,
    private val historyDao: WatchHistoryDao,
    private val subscriptionDao: SubscriptionDao,
    private val playlistDao: LocalPlaylistDao,
    private val okHttpClient: OkHttpClient,
    val player: ExoPlayer
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private var sponsorCheckJob: Job? = null
    private var currentVideoId: String = ""

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                startSponsorBlockPolling()
                saveWatchHistory()
            } else {
                sponsorCheckJob?.cancel()
                saveWatchHistory()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                saveWatchHistory()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val cause = error.cause
            if (cause?.message?.contains("403") == true || cause?.message?.contains("410") == true) {
                // Stream URL expired or rate limited: auto refresh seamlessly
                val position = player.currentPosition
                viewModelScope.launch {
                    loadVideo(currentVideoId, resumePosition = position)
                }
            } else {
                _uiState.update {
                    it.copy(error = "Playback error: ${error.localizedMessage}")
                }
            }
        }
    }

    init {
        player.addListener(playerListener)
        loadPlaylists()
    }

    fun loadVideo(videoId: String, resumePosition: Long = 0L) {
        currentVideoId = videoId
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }

            // Observe subscription status
            launch {
                subscriptionDao.isSubscribed(videoId).collect { isSub ->
                    // Checked by channel id after stream loads
                }
            }

            repository.getStream(videoId)
                .onSuccess { stream ->
                    val channelId = stream.uploaderUrl.substringAfterLast("/")
                    val isSub = subscriptionDao.isSubscribed(channelId).first()

                    val qualities = stream.videoStreams.map { it.quality }.distinct()

                    _uiState.update {
                        it.copy(
                            stream = stream,
                            isLoading = false,
                            isSubscribed = isSub,
                            availableQualities = qualities
                        )
                    }

                    playStream(stream, resumePosition)

                    // Parallel non-blocking enhancements
                    launch { fetchSponsorSegments(videoId) }
                    launch { fetchDislikes(videoId) }
                    launch { fetchDeArrow(videoId) }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(isLoading = false, error = buildError(e))
                    }
                }
        }
    }

    private fun playStream(stream: StreamResponse, resumePosition: Long) {
        val httpFactory = OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent("Mozilla/5.0 (Android 14; Mobile; rv:126.0) Gecko/126.0 Firefox/126.0")

        val mediaSource: MediaSource? = when {
            // 1. HLS Manifest (m3u8)
            !stream.hls.isNullOrBlank() -> {
                val mediaItem = MediaItem.Builder()
                    .setUri(stream.hls)
                    .setMimeType(MimeTypes.APPLICATION_M3U8)
                    .build()
                HlsMediaSource.Factory(httpFactory).createMediaSource(mediaItem)
            }
            // 2. DASH Manifest (mpd)
            !stream.dash.isNullOrBlank() -> {
                val mediaItem = MediaItem.Builder()
                    .setUri(stream.dash)
                    .setMimeType(MimeTypes.APPLICATION_MPD)
                    .build()
                DashMediaSource.Factory(httpFactory).createMediaSource(mediaItem)
            }
            // 3. Progressive or Adaptive Streams
            stream.videoStreams.isNotEmpty() -> {
                val chosenVideo = stream.videoStreams.firstOrNull { !it.videoOnly }
                    ?: stream.videoStreams.first()
                val bestAudio = stream.audioStreams.maxByOrNull { it.bitrate }

                if (chosenVideo.videoOnly && bestAudio != null && bestAudio.url.isNotBlank()) {
                    // Multiplex video-only and audio streams with MergingMediaSource
                    val videoSource = ProgressiveMediaSource.Factory(httpFactory)
                        .createMediaSource(MediaItem.fromUri(chosenVideo.url))
                    val audioSource = ProgressiveMediaSource.Factory(httpFactory)
                        .createMediaSource(MediaItem.fromUri(bestAudio.url))
                    MergingMediaSource(videoSource, audioSource)
                } else {
                    ProgressiveMediaSource.Factory(httpFactory)
                        .createMediaSource(MediaItem.fromUri(chosenVideo.url))
                }
            }
            // 4. Audio-only stream
            stream.audioStreams.isNotEmpty() -> {
                val audio = stream.audioStreams.maxByOrNull { it.bitrate } ?: stream.audioStreams.first()
                ProgressiveMediaSource.Factory(httpFactory)
                    .createMediaSource(MediaItem.fromUri(audio.url))
            }
            else -> null
        }

        if (mediaSource != null) {
            player.setMediaSource(mediaSource)
            player.prepare()
            if (resumePosition > 0) player.seekTo(resumePosition)
            player.play()
        } else {
            _uiState.update { it.copy(error = "No playable media stream found") }
        }
    }

    fun selectQuality(quality: String) {
        val stream = _uiState.value.stream ?: return
        val currentPos = player.currentPosition
        _uiState.update { it.copy(currentQuality = quality, showQualityDialog = false) }

        val httpFactory = OkHttpDataSource.Factory(okHttpClient)
        val selectedVideo = stream.videoStreams.firstOrNull { it.quality == quality }
            ?: stream.videoStreams.firstOrNull() ?: return
        val bestAudio = stream.audioStreams.maxByOrNull { it.bitrate }

        val source: MediaSource = if (selectedVideo.videoOnly && bestAudio != null) {
            val vSource = ProgressiveMediaSource.Factory(httpFactory).createMediaSource(MediaItem.fromUri(selectedVideo.url))
            val aSource = ProgressiveMediaSource.Factory(httpFactory).createMediaSource(MediaItem.fromUri(bestAudio.url))
            MergingMediaSource(vSource, aSource)
        } else {
            ProgressiveMediaSource.Factory(httpFactory).createMediaSource(MediaItem.fromUri(selectedVideo.url))
        }

        player.setMediaSource(source)
        player.prepare()
        player.seekTo(currentPos)
        player.play()
    }

    private fun saveWatchHistory() {
        val stream = _uiState.value.stream ?: return
        if (currentVideoId.isBlank()) return
        viewModelScope.launch {
            historyDao.insertOrUpdate(
                WatchHistoryEntity(
                    videoId = currentVideoId,
                    title = _uiState.value.displayTitle ?: stream.title,
                    thumbnail = stream.thumbnail,
                    uploaderName = stream.uploader,
                    duration = stream.duration,
                    watchedAt = System.currentTimeMillis(),
                    watchPositionMs = player.currentPosition
                )
            )
        }
    }

    private suspend fun fetchSponsorSegments(videoId: String) {
        val enabled = prefs.sponsorBlockEnabled.first()
        if (!enabled) return
        repository.getSponsorSegments(videoId)
            .onSuccess { segments ->
                _uiState.update { it.copy(sponsorSegments = segments) }
            }
    }

    private suspend fun fetchDislikes(videoId: String) {
        val enabled = prefs.rydEnabled.first()
        if (!enabled) return
        repository.getDislikeCount(videoId)
            .onSuccess { ryd ->
                _uiState.update { it.copy(dislikes = ryd.dislikes) }
            }
    }

    private suspend fun fetchDeArrow(videoId: String) {
        val enabled = prefs.deArrowEnabled.first()
        if (!enabled) return
        repository.getDeArrow(videoId)
            .onSuccess { dearrow ->
                val bestTitle = dearrow.titles
                    .filter { !it.original && it.votes >= 0 }
                    .maxByOrNull { it.votes }?.title
                _uiState.update { it.copy(displayTitle = bestTitle) }
            }
    }

    private fun startSponsorBlockPolling() {
        sponsorCheckJob?.cancel()
        sponsorCheckJob = viewModelScope.launch {
            while (isActive) {
                val currentMs = player.currentPosition
                val segments = _uiState.value.sponsorSegments
                val active = segments.firstOrNull { seg ->
                    currentMs >= seg.startMs && currentMs < seg.endMs
                }
                if (active != null) {
                    _uiState.update {
                        it.copy(
                            showSponsorSkipBanner = true,
                            currentSponsorCategory = active.category
                        )
                    }
                } else {
                    _uiState.update { it.copy(showSponsorSkipBanner = false) }
                }
                delay(500)
            }
        }
    }

    fun skipCurrentSegment() {
        val currentMs = player.currentPosition
        val segment = _uiState.value.sponsorSegments.firstOrNull { seg ->
            currentMs >= seg.startMs && currentMs < seg.endMs
        }
        segment?.let { player.seekTo(it.endMs) }
        _uiState.update { it.copy(showSponsorSkipBanner = false) }
    }

    fun seekToChapter(startSec: Long) {
        player.seekTo(startSec * 1000)
    }

    fun loadComments(videoId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingComments = true) }
            repository.getComments(videoId)
                .onSuccess { result ->
                    _uiState.update {
                        it.copy(
                            comments = result.comments,
                            commentsNextPage = result.nextpage,
                            isLoadingComments = false
                        )
                    }
                }
                .onFailure {
                    _uiState.update { it.copy(isLoadingComments = false) }
                }
        }
    }

    fun toggleSubscription() {
        val stream = _uiState.value.stream ?: return
        val channelId = stream.uploaderUrl.substringAfterLast("/")
        viewModelScope.launch {
            val currentlySubbed = _uiState.value.isSubscribed
            if (currentlySubbed) {
                subscriptionDao.deleteByChannelId(channelId)
                _uiState.update { it.copy(isSubscribed = false) }
            } else {
                subscriptionDao.insert(
                    LocalSubscriptionEntity(
                        channelId = channelId,
                        name = stream.uploader,
                        avatarUrl = stream.uploaderAvatar,
                        verified = stream.uploaderVerified
                    )
                )
                _uiState.update { it.copy(isSubscribed = true) }
            }
        }
    }

    private fun loadPlaylists() {
        viewModelScope.launch {
            playlistDao.getAllPlaylists().collect { lists ->
                _uiState.update { it.copy(playlists = lists) }
            }
        }
    }

    fun showPlaylistDialog(show: Boolean = true) {
        _uiState.update { it.copy(showPlaylistDialog = show) }
    }

    fun showQualityDialog(show: Boolean = true) {
        _uiState.update { it.copy(showQualityDialog = show) }
    }

    fun createPlaylistAndAdd(name: String) {
        val stream = _uiState.value.stream ?: return
        viewModelScope.launch {
            val id = playlistDao.createPlaylist(LocalPlaylistEntity(name = name))
            playlistDao.addVideoToPlaylist(
                LocalPlaylistVideoEntity(
                    playlistId = id,
                    videoId = currentVideoId,
                    title = stream.title,
                    thumbnail = stream.thumbnail,
                    uploaderName = stream.uploader,
                    duration = stream.duration
                )
            )
            _uiState.update { it.copy(showPlaylistDialog = false) }
        }
    }

    fun addVideoToExistingPlaylist(playlistId: Long) {
        val stream = _uiState.value.stream ?: return
        viewModelScope.launch {
            playlistDao.addVideoToPlaylist(
                LocalPlaylistVideoEntity(
                    playlistId = playlistId,
                    videoId = currentVideoId,
                    title = stream.title,
                    thumbnail = stream.thumbnail,
                    uploaderName = stream.uploader,
                    duration = stream.duration
                )
            )
            _uiState.update { it.copy(showPlaylistDialog = false) }
        }
    }

    fun like() {
        // Local UI feedback only – actual like requires OAuth which is out of scope
        // Could be extended with YouTube Data API v3 in future
    }

    fun dislike() {
        // Local UI feedback only
    }

    fun showDownloadDialog() {
        // Show quality picker for download
        _uiState.update { it.copy(showQualityDialog = true) }
    }

    fun shareVideo(context: Context, videoId: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "https://youtu.be/$videoId")
        }
        context.startActivity(Intent.createChooser(intent, "Share via"))
    }

    private fun buildError(e: Throwable): String = when {
        e.message?.contains("ReCaptcha") == true ->
            "YouTube rate limit. Switch source or instance in Settings."
        e.message?.contains("429") == true ->
            "Too many requests. Please wait a moment."
        e.message?.contains("timeout") == true ->
            "Connection timed out. Check your internet."
        else -> "Failed to load video: ${e.localizedMessage}"
    }

    override fun onCleared() {
        saveWatchHistory()
        player.removeListener(playerListener)
        player.release()
        super.onCleared()
    }
}
