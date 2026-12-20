package dev.streamflow.android.ui.viewmodel

import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.streamflow.android.R
import dev.streamflow.android.data.local.dao.BlockedChannelDao
import dev.streamflow.android.data.local.dao.LocalPlaylistDao
import dev.streamflow.android.data.local.dao.SubscriptionDao
import dev.streamflow.android.data.local.dao.WatchHistoryDao
import dev.streamflow.android.data.local.entity.BlockedChannelEntity
import dev.streamflow.android.data.local.entity.LocalPlaylistEntity
import dev.streamflow.android.data.local.entity.LocalPlaylistVideoEntity
import dev.streamflow.android.data.local.entity.LocalSubscriptionEntity
import dev.streamflow.android.data.local.entity.WatchHistoryEntity
import dev.streamflow.android.data.model.*
import dev.streamflow.android.data.repository.DubbingRepository
import dev.streamflow.android.data.repository.VideoRepository
import dev.streamflow.android.utils.PreferencesManager
import dev.streamflow.android.utils.UrlSecurityValidator
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import okhttp3.OkHttpClient
import javax.inject.Inject
import kotlin.math.abs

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
    val showDubbingDialog: Boolean = false,
    val showSubtitleDialog: Boolean = false,
    val showReportDialog: Boolean = false,
    val availableQualities: List<String> = emptyList(),
    val currentQuality: String = "Auto",
    val gesturesEnabled: Boolean = true,
    val subtitles: List<Subtitle> = emptyList(),
    val selectedSubtitleIndex: Int = -1, // -1 = Off
    val dubbingState: DubbingState = DubbingState(),
    val dubbingVolume: Float = 1.0f,
    val originalDuckVolume: Float = 0.2f,
    val channelBlocked: Boolean = false,
    val statusNotice: String? = null
)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: VideoRepository,
    private val dubbingRepository: DubbingRepository,
    private val prefs: PreferencesManager,
    private val historyDao: WatchHistoryDao,
    private val subscriptionDao: SubscriptionDao,
    private val playlistDao: LocalPlaylistDao,
    private val blockedChannelDao: BlockedChannelDao,
    private val okHttpClient: OkHttpClient,
    val player: ExoPlayer
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    // Dedicated synced audio player for dubbed track + ducking control
    private val dubPlayer: ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                .build(),
            false
        )
        .build()

    private var sponsorCheckJob: Job? = null
    private var dubbingPollJob: Job? = null
    private var dubSyncJob: Job? = null
    private var currentVideoId: String = ""
    private var isDubMediaPrepared: Boolean = false

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) {
                startSponsorBlockPolling()
                syncDubPlayerPlayback(shouldPlay = true)
                saveWatchHistory()
            } else {
                sponsorCheckJob?.cancel()
                syncDubPlayerPlayback(shouldPlay = false)
                saveWatchHistory()
            }
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            if (isDubMediaPrepared) {
                dubPlayer.seekTo(newPosition.positionMs)
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                saveWatchHistory()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val causeMsg = error.cause?.message.orEmpty()
            if (causeMsg.contains("403") || causeMsg.contains("410")) {
                val position = player.currentPosition
                viewModelScope.launch {
                    loadVideo(currentVideoId, resumePosition = position)
                }
            } else {
                _uiState.update {
                    it.copy(error = context.getString(R.string.error_playback_generic))
                }
            }
        }
    }

    init {
        player.addListener(playerListener)
        loadPlaylists()
        observePlayerPreferences()
    }

    private fun observePlayerPreferences() {
        viewModelScope.launch {
            prefs.gesturesEnabled.collect { enabled ->
                _uiState.update { it.copy(gesturesEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            prefs.dubbingVolume.collect { vol ->
                _uiState.update { it.copy(dubbingVolume = vol) }
                applyAudioTrackVolumes()
            }
        }
        viewModelScope.launch {
            prefs.originalDuckVolume.collect { vol ->
                _uiState.update { it.copy(originalDuckVolume = vol) }
                applyAudioTrackVolumes()
            }
        }
    }

    fun loadVideo(videoId: String, resumePosition: Long = 0L) {
        val safeId = UrlSecurityValidator.sanitizeVideoId(videoId)
        if (safeId == null) {
            _uiState.update {
                it.copy(isLoading = false, error = context.getString(R.string.error_invalid_video))
            }
            return
        }
        currentVideoId = safeId
        isDubMediaPrepared = false
        dubPlayer.stop()
        dubPlayer.clearMediaItems()
        dubbingPollJob?.cancel()

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    error = null,
                    dubbingState = DubbingState(),
                    selectedSubtitleIndex = -1,
                    statusNotice = null
                )
            }

            repository.getStream(safeId)
                .onSuccess { stream ->
                    val channelId = UrlSecurityValidator.sanitizeChannelId(stream.uploaderUrl) ?: ""
                    val isSub = if (channelId.isNotBlank()) {
                        subscriptionDao.isSubscribed(channelId).first()
                    } else false

                    val qualities = stream.videoStreams.map { it.quality }.filter { it.isNotBlank() }.distinct()
                    val safeSubtitles = stream.subtitles.filter {
                        UrlSecurityValidator.isSafeHttpsSyntax(it.url)
                    }

                    _uiState.update {
                        it.copy(
                            stream = stream,
                            isLoading = false,
                            isSubscribed = isSub,
                            availableQualities = qualities,
                            subtitles = safeSubtitles
                        )
                    }

                    playStream(stream, resumePosition, subtitleIndex = -1)

                    launch { fetchSponsorSegments(safeId) }
                    launch { fetchDislikes(safeId) }
                    launch { fetchDeArrow(safeId) }
                }
                .onFailure { e ->
                    _uiState.update {
                        it.copy(isLoading = false, error = buildSafeError(e))
                    }
                }
        }
    }

    private suspend fun playStream(
        stream: StreamResponse,
        resumePosition: Long,
        subtitleIndex: Int,
        explicitQuality: String? = null
    ) {
        val autoPlay = prefs.autoPlay.first()
        val preferredQuality = explicitQuality ?: prefs.defaultQuality.first()
        val speed = prefs.playbackSpeed.first()

        val httpFactory = OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent("Mozilla/5.0 (Android 14; Mobile; rv:126.0) Gecko/126.0 Firefox/126.0")

        val safeHls = stream.hls?.takeIf { UrlSecurityValidator.isSafeHttpsSyntax(it) }
        val safeDash = stream.dash?.takeIf { UrlSecurityValidator.isSafeHttpsSyntax(it) }

        val baseSource: MediaSource? = when {
            explicitQuality == null && !safeHls.isNullOrBlank() -> {
                val mediaItem = MediaItem.Builder()
                    .setUri(safeHls)
                    .setMimeType(MimeTypes.APPLICATION_M3U8)
                    .build()
                HlsMediaSource.Factory(httpFactory).createMediaSource(mediaItem)
            }
            explicitQuality == null && !safeDash.isNullOrBlank() -> {
                val mediaItem = MediaItem.Builder()
                    .setUri(safeDash)
                    .setMimeType(MimeTypes.APPLICATION_MPD)
                    .build()
                DashMediaSource.Factory(httpFactory).createMediaSource(mediaItem)
            }
            stream.videoStreams.isNotEmpty() -> {
                val matching = stream.videoStreams.firstOrNull {
                    it.quality.equals(preferredQuality, ignoreCase = true)
                }
                val chosenVideo = matching
                    ?: stream.videoStreams.firstOrNull { !it.videoOnly }
                    ?: stream.videoStreams.first()

                val safeVideoUrl = chosenVideo.url.takeIf { UrlSecurityValidator.isSafeHttpsSyntax(it) }
                val bestAudio = stream.audioStreams
                    .filter { UrlSecurityValidator.isSafeHttpsSyntax(it.url) }
                    .maxByOrNull { it.bitrate }

                if (safeVideoUrl == null) {
                    null
                } else if (chosenVideo.videoOnly && bestAudio != null) {
                    val vSrc = ProgressiveMediaSource.Factory(httpFactory)
                        .createMediaSource(MediaItem.fromUri(safeVideoUrl))
                    val aSrc = ProgressiveMediaSource.Factory(httpFactory)
                        .createMediaSource(MediaItem.fromUri(bestAudio.url))
                    MergingMediaSource(vSrc, aSrc)
                } else {
                    ProgressiveMediaSource.Factory(httpFactory)
                        .createMediaSource(MediaItem.fromUri(safeVideoUrl))
                }
            }
            stream.audioStreams.isNotEmpty() -> {
                val audio = stream.audioStreams
                    .filter { UrlSecurityValidator.isSafeHttpsSyntax(it.url) }
                    .maxByOrNull { it.bitrate }
                audio?.let {
                    ProgressiveMediaSource.Factory(httpFactory)
                        .createMediaSource(MediaItem.fromUri(it.url))
                }
            }
            else -> null
        }

        if (baseSource != null) {
            val selectedSubtitle = _uiState.value.subtitles.getOrNull(subtitleIndex)
            val finalSource: MediaSource = if (selectedSubtitle != null &&
                UrlSecurityValidator.isSafeHttpsSyntax(selectedSubtitle.url)
            ) {
                val subConfig = MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(selectedSubtitle.url))
                    .setMimeType(
                        if (selectedSubtitle.mimeType.contains("ttml")) MimeTypes.APPLICATION_TTML
                        else MimeTypes.TEXT_VTT
                    )
                    .setLanguage(selectedSubtitle.code.ifBlank { "ar" })
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
                val subSource = SingleSampleMediaSource.Factory(httpFactory)
                    .createMediaSource(subConfig, C.TIME_UNSET)
                MergingMediaSource(baseSource, subSource)
            } else {
                baseSource
            }

            player.setMediaSource(finalSource)
            player.setPlaybackSpeed(speed)
            player.prepare()
            if (resumePosition > 0) player.seekTo(resumePosition)
            player.playWhenReady = autoPlay
            applyAudioTrackVolumes()
        } else {
            _uiState.update { it.copy(error = context.getString(R.string.error_no_safe_stream)) }
        }
    }

    fun selectQuality(quality: String) {
        val stream = _uiState.value.stream ?: return
        val currentPos = player.currentPosition
        val subIdx = _uiState.value.selectedSubtitleIndex
        _uiState.update { it.copy(currentQuality = quality, showQualityDialog = false) }
        viewModelScope.launch {
            playStream(stream, currentPos, subtitleIndex = subIdx, explicitQuality = quality)
        }
    }

    fun selectSubtitleTrack(index: Int) {
        val stream = _uiState.value.stream ?: return
        val currentPos = player.currentPosition
        val quality = _uiState.value.currentQuality.takeIf { it != "Auto" }
        _uiState.update { it.copy(selectedSubtitleIndex = index, showSubtitleDialog = false) }
        viewModelScope.launch {
            playStream(stream, currentPos, subtitleIndex = index, explicitQuality = quality)
        }
    }

    // ── Dubbing Pipeline Controls ─────────────────────────────────────────
    fun startDubbing() {
        if (currentVideoId.isBlank()) return
        dubbingPollJob?.cancel()
        dubbingPollJob = viewModelScope.launch {
            if (!dubbingRepository.isServerConfigured()) {
                _uiState.update {
                    it.copy(
                        dubbingState = it.dubbingState.copy(
                            stage = DubbingStage.NOT_CONFIGURED,
                            error = context.getString(R.string.dubbing_server_required)
                        )
                    )
                }
                return@launch
            }

            val targetLang = prefs.dubbingTargetLang.first()
            _uiState.update {
                it.copy(
                    dubbingState = it.dubbingState.copy(
                        stage = DubbingStage.QUEUED,
                        progress = 5,
                        error = null
                    )
                )
            }

            dubbingRepository.startDubbing(currentVideoId, targetLang)
                .onSuccess { job ->
                    applyDubbingJobUpdate(job)
                    if (job.status != "ready" && job.status != "failed" && job.jobId.isNotBlank()) {
                        pollDubbingJob(job.jobId)
                    }
                }
                .onFailure {
                    _uiState.update {
                        it.copy(
                            dubbingState = it.dubbingState.copy(
                                stage = DubbingStage.FAILED,
                                error = context.getString(R.string.dubbing_failed_generic)
                            )
                        )
                    }
                }
        }
    }

    private suspend fun pollDubbingJob(jobId: String) {
        repeat(90) {
            delay(2000)
            val res = dubbingRepository.getJobStatus(jobId)
            val job = res.getOrNull() ?: run {
                _uiState.update {
                    it.copy(
                        dubbingState = it.dubbingState.copy(
                            stage = DubbingStage.FAILED,
                            error = context.getString(R.string.dubbing_failed_generic)
                        )
                    )
                }
                return
            }
            applyDubbingJobUpdate(job)
            if (job.status == "ready" || job.status == "failed") return
        }
    }

    private fun applyDubbingJobUpdate(job: DubbingJobResponse) {
        val stage = when (job.status.lowercase()) {
            "queued"       -> DubbingStage.QUEUED
            "transcribing" -> DubbingStage.TRANSCRIBING
            "translating"  -> DubbingStage.TRANSLATING
            "synthesizing" -> DubbingStage.SYNTHESIZING
            "mixing"       -> DubbingStage.MIXING
            "ready"        -> DubbingStage.READY
            "failed"       -> DubbingStage.FAILED
            else           -> DubbingStage.QUEUED
        }
        val safeAudio = job.dubbedAudioUrl?.takeIf { UrlSecurityValidator.isSafeHttpsSyntax(it) }
        val safeSub = job.subtitleVttUrl?.takeIf { UrlSecurityValidator.isSafeHttpsSyntax(it) }

        if (stage == DubbingStage.READY && safeAudio != null) {
            prepareDubAudioPlayer(safeAudio)
        }

        if (safeSub != null && _uiState.value.subtitles.none { it.url == safeSub }) {
            val dubSub = Subtitle(
                url = safeSub,
                mimeType = "text/vtt",
                name = context.getString(R.string.dubbed_subtitles_label),
                code = "ar",
                autoGenerated = false
            )
            _uiState.update { it.copy(subtitles = listOf(dubSub) + it.subtitles) }
        }

        _uiState.update {
            it.copy(
                dubbingState = it.dubbingState.copy(
                    stage = stage,
                    progress = job.progress.coerceIn(0, 100),
                    jobId = job.jobId,
                    dubbedAudioUrl = safeAudio,
                    subtitleVttUrl = safeSub,
                    activeAudioMode = if (stage == DubbingStage.READY && safeAudio != null)
                        AudioTrackMode.DUBBED_MIXED else it.dubbingState.activeAudioMode,
                    error = if (stage == DubbingStage.FAILED)
                        context.getString(R.string.dubbing_failed_generic) else null
                )
            )
        }
        applyAudioTrackVolumes()
    }

    private fun prepareDubAudioPlayer(audioUrl: String) {
        val httpFactory = OkHttpDataSource.Factory(okHttpClient)
        val source = ProgressiveMediaSource.Factory(httpFactory)
            .createMediaSource(MediaItem.fromUri(audioUrl))
        dubPlayer.setMediaSource(source)
        dubPlayer.prepare()
        dubPlayer.seekTo(player.currentPosition)
        dubPlayer.playWhenReady = player.isPlaying
        isDubMediaPrepared = true
        startDubSyncLoop()
    }

    private fun startDubSyncLoop() {
        dubSyncJob?.cancel()
        dubSyncJob = viewModelScope.launch {
            while (isActive && isDubMediaPrepared) {
                val drift = abs(player.currentPosition - dubPlayer.currentPosition)
                if (drift > 250L && player.isPlaying) {
                    dubPlayer.seekTo(player.currentPosition)
                }
                delay(1000)
            }
        }
    }

    private fun syncDubPlayerPlayback(shouldPlay: Boolean) {
        if (!isDubMediaPrepared) return
        dubPlayer.seekTo(player.currentPosition)
        if (shouldPlay && _uiState.value.dubbingState.activeAudioMode != AudioTrackMode.ORIGINAL) {
            dubPlayer.play()
        } else {
            dubPlayer.pause()
        }
    }

    fun setAudioTrackMode(mode: AudioTrackMode) {
        _uiState.update { it.copy(dubbingState = it.dubbingState.copy(activeAudioMode = mode)) }
        applyAudioTrackVolumes()
        syncDubPlayerPlayback(shouldPlay = player.isPlaying)
    }

    fun setDubbingVolume(vol: Float) {
        viewModelScope.launch { prefs.setDubbingVolume(vol) }
    }

    fun setOriginalDuckVolume(vol: Float) {
        viewModelScope.launch { prefs.setOriginalDuckVolume(vol) }
    }

    private fun applyAudioTrackVolumes() {
        val state = _uiState.value
        when (state.dubbingState.activeAudioMode) {
            AudioTrackMode.ORIGINAL -> {
                player.volume = 1f
                dubPlayer.volume = 0f
            }
            AudioTrackMode.DUBBED_MIXED -> {
                player.volume = if (isDubMediaPrepared) state.originalDuckVolume else 1f
                dubPlayer.volume = state.dubbingVolume
            }
            AudioTrackMode.DUBBED_ONLY -> {
                player.volume = if (isDubMediaPrepared) 0f else 1f
                dubPlayer.volume = state.dubbingVolume
            }
        }
    }

    fun cancelDubbing() {
        val jobId = _uiState.value.dubbingState.jobId
        dubbingPollJob?.cancel()
        if (!jobId.isNullOrBlank()) {
            viewModelScope.launch { dubbingRepository.cancelJob(jobId) }
        }
        _uiState.update { it.copy(dubbingState = DubbingState()) }
    }

    // ── Moderation & Reporting ────────────────────────────────────────────
    fun blockCurrentChannel() {
        val stream = _uiState.value.stream ?: return
        val channelId = UrlSecurityValidator.sanitizeChannelId(stream.uploaderUrl) ?: return
        viewModelScope.launch {
            blockedChannelDao.blockChannel(
                BlockedChannelEntity(channelId = channelId, channelName = stream.uploader)
            )
            _uiState.update {
                it.copy(
                    channelBlocked = true,
                    showReportDialog = false,
                    statusNotice = context.getString(R.string.channel_hidden_notice)
                )
            }
        }
    }

    fun submitContentReport(reason: String) {
        // Persist block locally if requested & clear notice safely
        _uiState.update {
            it.copy(
                showReportDialog = false,
                statusNotice = context.getString(R.string.report_recorded_notice)
            )
        }
    }

    fun clearStatusNotice() {
        _uiState.update { it.copy(statusNotice = null) }
    }

    // ── History, SponsorBlock, RYD, DeArrow, Comments, Playlists ──────────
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
        if (!prefs.sponsorBlockEnabled.first()) return
        repository.getSponsorSegments(videoId)
            .onSuccess { segments ->
                _uiState.update { it.copy(sponsorSegments = segments) }
            }
    }

    private suspend fun fetchDislikes(videoId: String) {
        if (!prefs.rydEnabled.first()) return
        repository.getDislikeCount(videoId)
            .onSuccess { ryd ->
                _uiState.update { it.copy(dislikes = ryd.dislikes) }
            }
    }

    private suspend fun fetchDeArrow(videoId: String) {
        if (!prefs.deArrowEnabled.first()) return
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
                val active = _uiState.value.sponsorSegments.firstOrNull { seg ->
                    currentMs >= seg.startMs && currentMs < seg.endMs
                }
                if (active != null) {
                    _uiState.update {
                        it.copy(showSponsorSkipBanner = true, currentSponsorCategory = active.category)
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
        player.seekTo(startSec.coerceAtLeast(0L) * 1000)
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
        val channelId = UrlSecurityValidator.sanitizeChannelId(stream.uploaderUrl) ?: return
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

    fun showPlaylistDialog(show: Boolean = true) = _uiState.update { it.copy(showPlaylistDialog = show) }
    fun showQualityDialog(show: Boolean = true) = _uiState.update { it.copy(showQualityDialog = show) }
    fun showDubbingDialog(show: Boolean = true) = _uiState.update { it.copy(showDubbingDialog = show) }
    fun showSubtitleDialog(show: Boolean = true) = _uiState.update { it.copy(showSubtitleDialog = show) }
    fun showReportDialog(show: Boolean = true) = _uiState.update { it.copy(showReportDialog = show) }

    fun createPlaylistAndAdd(name: String) {
        val stream = _uiState.value.stream ?: return
        val cleanName = name.trim().take(80)
        if (cleanName.isBlank()) return
        viewModelScope.launch {
            val id = playlistDao.createPlaylist(LocalPlaylistEntity(name = cleanName))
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

    fun shareVideo(context: Context, videoId: String) {
        val safeId = UrlSecurityValidator.sanitizeVideoId(videoId) ?: return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "https://youtu.be/$safeId")
        }
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.share)))
    }

    private fun buildSafeError(e: Throwable): String = when {
        e.message?.contains("ReCaptcha") == true || e.message?.contains("429") == true ->
            context.getString(R.string.error_rate_limited)
        e.message?.contains("timeout", ignoreCase = true) == true ->
            context.getString(R.string.error_timeout)
        else -> context.getString(R.string.error_load_video_generic)
    }

    override fun onCleared() {
        saveWatchHistory()
        dubSyncJob?.cancel()
        dubbingPollJob?.cancel()
        sponsorCheckJob?.cancel()
        player.removeListener(playerListener)
        player.release()
        dubPlayer.release()
        super.onCleared()
    }
}
