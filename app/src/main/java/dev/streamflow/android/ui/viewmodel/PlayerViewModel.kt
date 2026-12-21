package dev.streamflow.android.ui.viewmodel

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.streamflow.android.R
import dev.streamflow.android.data.local.dao.BlockedChannelDao
import dev.streamflow.android.data.local.dao.DownloadDao
import dev.streamflow.android.data.local.dao.LocalPlaylistDao
import dev.streamflow.android.data.local.dao.SubscriptionDao
import dev.streamflow.android.data.local.dao.WatchHistoryDao
import dev.streamflow.android.data.local.entity.BlockedChannelEntity
import dev.streamflow.android.data.local.entity.LocalPlaylistEntity
import dev.streamflow.android.data.local.entity.LocalPlaylistVideoEntity
import dev.streamflow.android.data.local.entity.LocalSubscriptionEntity
import dev.streamflow.android.data.local.entity.WatchHistoryEntity
import dev.streamflow.android.data.model.*
import dev.streamflow.android.data.repository.ContentBlockedException
import dev.streamflow.android.data.repository.DubbingRepository
import dev.streamflow.android.data.repository.VideoRepository
import dev.streamflow.android.service.PlayerService
import dev.streamflow.android.utils.ContentModeration
import dev.streamflow.android.utils.DownloadManager
import dev.streamflow.android.utils.DownloadProgress
import dev.streamflow.android.utils.AdaptiveVideoQualitySelector
import dev.streamflow.android.utils.PlaybackSession
import dev.streamflow.android.utils.PreferencesManager
import dev.streamflow.android.utils.UrlSecurityValidator
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import okhttp3.OkHttpClient
import java.io.File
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
    val isLoadingMoreComments: Boolean = false,
    val sponsorSegments: List<SponsorSegment> = emptyList(),
    val sponsorAutoSkip: Boolean = true,
    val playlists: List<LocalPlaylistEntity> = emptyList(),
    val showPlaylistDialog: Boolean = false,
    val showQualityDialog: Boolean = false,
    val showDubbingDialog: Boolean = false,
    val showSubtitleDialog: Boolean = false,
    val showReportDialog: Boolean = false,
    val showDownloadDialog: Boolean = false,
    val availableQualities: List<String> = emptyList(),
    val currentQuality: String = "Auto",
    val gesturesEnabled: Boolean = true,
    val pipEnabled: Boolean = true,
    val backgroundPlayEnabled: Boolean = true,
    val subtitles: List<Subtitle> = emptyList(),
    val selectedSubtitleIndex: Int = -1, // -1 = Off
    val dubbingState: DubbingState = DubbingState(),
    val dubbingVolume: Float = 1.0f,
    val originalDuckVolume: Float = 0.2f,
    val channelBlocked: Boolean = false,
    val isLocalPlayback: Boolean = false,
    val isInPipMode: Boolean = false,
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
    private val downloadDao: DownloadDao,
    private val downloadManager: DownloadManager,
    private val playbackSession: PlaybackSession,
    private val okHttpClient: OkHttpClient,
    private val bandwidthMeter: DefaultBandwidthMeter,
    val player: ExoPlayer
) : ViewModel() {

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    /** Live download progress/status keyed by videoId (shared app-wide). */
    val downloadStatus: StateFlow<Map<String, DownloadProgress>> = downloadManager.progress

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
    private var expiredUrlReloads: Int = 0
    private val autoSkippedSegments = mutableSetOf<String>()

    // Application-independent scope used only to persist the last position on exit
    // (viewModelScope is already cancelled when onCleared runs).
    private val exitScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            playbackSession.isPlaying = isPlaying
            if (isPlaying) {
                startSponsorBlockPolling()
                syncDubPlayerPlayback(shouldPlay = true)
                saveWatchHistory()
                if (_uiState.value.backgroundPlayEnabled) PlayerService.start(context)
            } else {
                sponsorCheckJob?.cancel()
                _uiState.update { it.copy(showSponsorSkipBanner = false) }
                syncDubPlayerPlayback(shouldPlay = false)
                saveWatchHistory()
                PlayerService.stop(context)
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
            val causeMsg = (error.cause?.message.orEmpty() + " " + error.message.orEmpty())
            if (causeMsg.contains("403") || causeMsg.contains("410")) {
                val position = player.currentPosition
                if (expiredUrlReloads < MAX_EXPIRED_URL_RELOADS) {
                    expiredUrlReloads++
                    viewModelScope.launch { reloadExpiredStream(position) }
                } else {
                    _uiState.update {
                        it.copy(error = context.getString(R.string.error_playback_generic))
                    }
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
        PlaybackSession.onExternalStop = { player.pause() }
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
            prefs.pipEnabled.collect { enabled ->
                playbackSession.pipEnabled = enabled
                _uiState.update { it.copy(pipEnabled = enabled) }
            }
        }
        viewModelScope.launch {
            prefs.backgroundPlay.collect { enabled ->
                _uiState.update { it.copy(backgroundPlayEnabled = enabled) }
                if (enabled) {
                    if (player.isPlaying) PlayerService.start(context)
                } else {
                    PlayerService.stop(context)
                }
            }
        }
        viewModelScope.launch {
            prefs.playbackSpeed.collect { speed ->
                player.setPlaybackSpeed(speed)
            }
        }
        viewModelScope.launch {
            playbackSession.inPipMode.collect { inPip ->
                _uiState.update { it.copy(isInPipMode = inPip) }
            }
        }
        viewModelScope.launch {
            prefs.sponsorAutoSkip.collect { enabled ->
                _uiState.update { it.copy(sponsorAutoSkip = enabled) }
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
        expiredUrlReloads = 0
        autoSkippedSegments.clear()
        isDubMediaPrepared = false
        dubPlayer.stop()
        dubPlayer.clearMediaItems()
        dubbingPollJob?.cancel()
        dubSyncJob?.cancel()
        sponsorCheckJob?.cancel()

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = true,
                    error = null,
                    stream = null,
                    displayTitle = null,
                    dislikes = null,
                    sponsorSegments = emptyList(),
                    showSponsorSkipBanner = false,
                    comments = emptyList(),
                    commentsNextPage = null,
                    isLoadingComments = false,
                    isLoadingMoreComments = false,
                    channelBlocked = false,
                    currentQuality = "Auto",
                    availableQualities = emptyList(),
                    subtitles = emptyList(),
                    selectedSubtitleIndex = -1,
                    showQualityDialog = false,
                    showSubtitleDialog = false,
                    showDubbingDialog = false,
                    showDownloadDialog = false,
                    showReportDialog = false,
                    showPlaylistDialog = false,
                    isLocalPlayback = false,
                    dubbingState = DubbingState(),
                    statusNotice = null
                )
            }

            val localFile = localDownloadFile(safeId)

            repository.getStream(safeId)
                .onSuccess { stream ->
                    val channelId = UrlSecurityValidator.sanitizeChannelId(stream.uploaderUrl) ?: ""
                    val isSub = if (channelId.isNotBlank()) {
                        subscriptionDao.isSubscribed(channelId).first()
                    } else false

                    val qualities = (listOf("Auto") + stream.videoStreams
                        .map { it.quality }
                        .filter { it.isNotBlank() })
                        .distinct()
                    val safeSubtitles = stream.subtitles.filter {
                        UrlSecurityValidator.isSafeHttpsSyntax(it.url)
                    }
                    val defaultQuality = prefs.defaultQuality.first()
                    val initialQuality = defaultQuality.takeIf {
                        it.isNotBlank() && !it.equals("auto", ignoreCase = true)
                    } ?: "Auto"

                    _uiState.update {
                        it.copy(
                            stream = stream,
                            isLoading = false,
                            isSubscribed = isSub,
                            availableQualities = qualities,
                            currentQuality = initialQuality,
                            subtitles = safeSubtitles,
                            isLocalPlayback = localFile != null
                        )
                    }

                    playStream(stream, resumePosition, subtitleIndex = -1, localFile = localFile)

                    launch { fetchSponsorSegments(safeId) }
                    launch { fetchDislikes(safeId) }
                    launch { fetchDeArrow(safeId) }
                }
                .onFailure { e ->
                    if (e is ContentBlockedException) {
                        showBlockedNotice()
                        return@onFailure
                    }
                    if (localFile != null) {
                        // Offline playback from downloaded copy — still respect moderation.
                        val localEntry = downloadDao.getByVideoId(safeId)
                        val offlineTitle = localEntry?.title.orEmpty()
                        if (ContentModeration.isBlockedText(
                                offlineTitle,
                                prefs.blockWomenContent.first(),
                                prefs.blockMusicContent.first()
                            )
                        ) {
                            showBlockedNotice()
                            return@onFailure
                        }
                        val offlineStream = StreamResponse(
                            title = offlineTitle,
                            thumbnail = localEntry?.thumbnail.orEmpty()
                        )
                        _uiState.update {
                            it.copy(
                                stream = offlineStream,
                                isLoading = false,
                                isLocalPlayback = true
                            )
                        }
                        playStream(offlineStream, resumePosition, subtitleIndex = -1, localFile = localFile)
                    } else {
                        _uiState.update {
                            it.copy(isLoading = false, error = buildSafeError(e))
                        }
                    }
                }
        }
    }

    private fun showBlockedNotice() {
        _uiState.update {
            it.copy(
                isLoading = false,
                error = null,
                channelBlocked = true,
                statusNotice = context.getString(R.string.content_blocked_notice)
            )
        }
    }

    private suspend fun reloadExpiredStream(position: Long) {
        val id = currentVideoId
        repository.getStream(id)
            .onSuccess { stream ->
                _uiState.update { it.copy(stream = stream, error = null) }
                val local = localDownloadFile(id)
                playStream(
                    stream,
                    position,
                    subtitleIndex = _uiState.value.selectedSubtitleIndex,
                    qualityOverride = _uiState.value.currentQuality,
                    localFile = local
                )
            }
            .onFailure { e ->
                if (e is ContentBlockedException) {
                    showBlockedNotice()
                } else {
                    _uiState.update { it.copy(error = buildSafeError(e)) }
                }
            }
    }

    private suspend fun localDownloadFile(videoId: String): File? {
        val entry = downloadDao.getByVideoId(videoId) ?: return null
        val base = File(context.filesDir, "downloads").canonicalPath
        val file = File(entry.filePath)
        if (!file.exists() || file.length() < 10_000L) return null
        if (!file.canonicalPath.startsWith(base + File.separator)) return null
        return file
    }

    /**
     * @param qualityOverride null = use the saved default quality preference,
     * "auto" = adaptive HLS/DASH (or best fallback), otherwise a fixed quality label.
     */
    private suspend fun playStream(
        stream: StreamResponse,
        resumePosition: Long,
        subtitleIndex: Int,
        qualityOverride: String? = null,
        localFile: File? = null
    ) {
        val autoPlay = prefs.autoPlay.first()
        val speed = prefs.playbackSpeed.first()
        val defaultQuality = prefs.defaultQuality.first()
        val requestedQuality: String? = when {
            qualityOverride == null ->
                defaultQuality.takeIf { it.isNotBlank() && !it.equals("auto", ignoreCase = true) }
            qualityOverride.equals("auto", ignoreCase = true) -> null
            else -> qualityOverride
        }

        val httpFactory = OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent(USER_AGENT)
            .setTransferListener(bandwidthMeter)

        // 1) Downloaded local file has priority (offline playback).
        if (localFile != null) {
            val localSource = ProgressiveMediaSource.Factory(DefaultDataSource.Factory(context))
                .createMediaSource(MediaItem.fromUri(Uri.fromFile(localFile)))
            player.setMediaSource(localSource)
            player.setPlaybackSpeed(speed)
            player.prepare()
            if (resumePosition > 0) player.seekTo(resumePosition)
            player.playWhenReady = autoPlay
            return
        }

        val safeHls = stream.hls?.takeIf {
            requestedQuality == null && UrlSecurityValidator.isSafeHttpsSyntax(it)
        }
        val safeDash = stream.dash?.takeIf {
            requestedQuality == null && UrlSecurityValidator.isSafeHttpsSyntax(it)
        }

        val baseSource: MediaSource? = when {
            requestedQuality == null && !safeHls.isNullOrBlank() -> {
                val mediaItem = MediaItem.Builder()
                    .setUri(safeHls)
                    .setMimeType(MimeTypes.APPLICATION_M3U8)
                    .build()
                HlsMediaSource.Factory(httpFactory).createMediaSource(mediaItem)
            }
            requestedQuality == null && !safeDash.isNullOrBlank() -> {
                val mediaItem = MediaItem.Builder()
                    .setUri(safeDash)
                    .setMimeType(MimeTypes.APPLICATION_MPD)
                    .build()
                DashMediaSource.Factory(httpFactory).createMediaSource(mediaItem)
            }
            stream.videoStreams.isNotEmpty() -> {
                val automaticStream = if (requestedQuality == null) {
                    AdaptiveVideoQualitySelector.choose(
                        stream.videoStreams,
                        bandwidthMeter.bitrateEstimate
                    )
                } else {
                    null
                }
                // Prefer a muxed (video+audio) stream of the requested quality.
                val matching = requestedQuality?.let { q ->
                    stream.videoStreams.firstOrNull {
                        it.quality.equals(q, ignoreCase = true) && !it.videoOnly
                    } ?: stream.videoStreams.firstOrNull {
                        it.quality.equals(q, ignoreCase = true)
                    }
                } ?: automaticStream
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
        val normalized = if (quality.equals("Auto", ignoreCase = true)) "Auto" else quality
        _uiState.update { it.copy(currentQuality = normalized, showQualityDialog = false) }
        viewModelScope.launch {
            playStream(
                stream,
                currentPos,
                subtitleIndex = subIdx,
                qualityOverride = if (normalized == "Auto") "auto" else normalized,
                localFile = localDownloadFile(currentVideoId)
            )
        }
    }

    fun selectSubtitleTrack(index: Int) {
        val stream = _uiState.value.stream ?: return
        val currentPos = player.currentPosition
        val quality = _uiState.value.currentQuality
        _uiState.update { it.copy(selectedSubtitleIndex = index, showSubtitleDialog = false) }
        viewModelScope.launch {
            playStream(
                stream,
                currentPos,
                subtitleIndex = index,
                qualityOverride = quality,
                localFile = localDownloadFile(currentVideoId)
            )
        }
    }

    // ── Downloads ─────────────────────────────────────────────────────────
    fun showDownloadDialog(show: Boolean = true) = _uiState.update { it.copy(showDownloadDialog = show) }

    /** @param qualityLabel a muxed video quality label, or "audio" for audio-only. */
    fun startDownload(qualityLabel: String) {
        val stream = _uiState.value.stream ?: return
        val id = currentVideoId
        if (id.isBlank()) return
        val selected: Pair<String, String>? // (url, extension)
        val label: String

        if (qualityLabel == DOWNLOAD_AUDIO) {
            val audio = stream.audioStreams
                .filter { UrlSecurityValidator.isSafeHttpsSyntax(it.url) }
                .maxByOrNull { it.bitrate }
            if (audio == null) {
                _uiState.update { it.copy(showDownloadDialog = false, statusNotice = context.getString(R.string.download_no_stream)) }
                return
            }
            val ext = if (audio.mimeType.contains("webm", ignoreCase = true)) "webm" else "m4a"
            selected = audio.url to ext
            label = context.getString(R.string.audio_only)
        } else {
            val muxed = stream.videoStreams.filter {
                !it.videoOnly && UrlSecurityValidator.isSafeHttpsSyntax(it.url)
            }
            val chosen = muxed.firstOrNull { it.quality.equals(qualityLabel, ignoreCase = true) }
                ?: muxed.maxByOrNull { maxOf(it.height, it.bitrate / 1000) }
            if (chosen == null) {
                _uiState.update { it.copy(showDownloadDialog = false, statusNotice = context.getString(R.string.download_no_muxed_stream)) }
                return
            }
            val ext = when {
                chosen.mimeType.contains("webm", ignoreCase = true) -> "webm"
                chosen.mimeType.contains("3gpp", ignoreCase = true) -> "3gp"
                else -> "mp4"
            }
            selected = chosen.url to ext
            label = chosen.quality.ifBlank { "MP4" }
        }

        downloadManager.enqueue(
            videoId = id,
            title = stream.title,
            thumbnail = stream.thumbnail,
            uploaderName = stream.uploader,
            duration = stream.duration,
            url = selected.first,
            extension = selected.second,
            quality = label
        )
        _uiState.update {
            it.copy(
                showDownloadDialog = false,
                statusNotice = context.getString(R.string.download_started)
            )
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
        _uiState.update {
            it.copy(
                dubbingState = it.dubbingState.copy(
                    stage = DubbingStage.FAILED,
                    error = context.getString(R.string.dubbing_failed_generic)
                )
            )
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

    // ── Moderation ────────────────────────────────────────────────────────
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

    fun clearStatusNotice() {
        _uiState.update { it.copy(statusNotice = null) }
    }

    // ── Lifecycle helper ──────────────────────────────────────────────────
    /** Called when the Activity goes to background (ON_STOP). */
    fun onAppBackgrounded() {
        if (!_uiState.value.backgroundPlayEnabled &&
            player.isPlaying &&
            !playbackSession.inPipMode.value
        ) {
            player.pause()
        }
    }

    // ── History, SponsorBlock, RYD, DeArrow, Comments, Playlists ──────────
    private fun saveWatchHistory() {
        val stream = _uiState.value.stream ?: return
        if (currentVideoId.isBlank()) return
        val position = player.currentPosition
        val title = _uiState.value.displayTitle ?: stream.title
        viewModelScope.launch {
            historyDao.insertOrUpdate(
                WatchHistoryEntity(
                    videoId = currentVideoId,
                    title = title,
                    thumbnail = stream.thumbnail,
                    uploaderName = stream.uploader,
                    duration = stream.duration,
                    watchedAt = System.currentTimeMillis(),
                    watchPositionMs = position
                )
            )
        }
    }

    private fun saveWatchHistoryOnExit() {
        val stream = _uiState.value.stream ?: return
        val id = currentVideoId
        if (id.isBlank()) return
        val position = runCatching { player.currentPosition }.getOrDefault(0L)
        val title = _uiState.value.displayTitle ?: stream.title
        exitScope.launch {
            runCatching {
                historyDao.insertOrUpdate(
                    WatchHistoryEntity(
                        videoId = id,
                        title = title,
                        thumbnail = stream.thumbnail,
                        uploaderName = stream.uploader,
                        duration = stream.duration,
                        watchedAt = System.currentTimeMillis(),
                        watchPositionMs = position
                    )
                )
            }
        }
    }

    private suspend fun fetchSponsorSegments(videoId: String) {
        if (!prefs.sponsorBlockEnabled.first()) return
        repository.getSponsorSegments(videoId)
            .onSuccess { segments ->
                autoSkippedSegments.clear()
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
                val state = _uiState.value
                val currentMs = player.currentPosition
                val active = state.sponsorSegments.firstOrNull { seg ->
                    currentMs >= seg.startMs && currentMs < seg.endMs
                }
                if (active != null) {
                    val canAutoSkip = state.sponsorAutoSkip &&
                        active.UUID.isNotBlank() &&
                        autoSkippedSegments.add(active.UUID)
                    if (canAutoSkip) {
                        player.seekTo(active.endMs)
                        _uiState.update {
                            it.copy(showSponsorSkipBanner = false, currentSponsorCategory = active.category)
                        }
                    } else if (!state.sponsorAutoSkip) {
                        _uiState.update {
                            it.copy(showSponsorSkipBanner = true, currentSponsorCategory = active.category)
                        }
                    }
                } else if (state.showSponsorSkipBanner) {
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
        segment?.let {
            autoSkippedSegments.add(it.UUID)
            player.seekTo(it.endMs)
        }
        _uiState.update { it.copy(showSponsorSkipBanner = false) }
    }

    fun seekToChapter(startSec: Long) {
        player.seekTo(startSec.coerceAtLeast(0L) * 1000)
    }

    fun loadComments(videoId: String) {
        val safeId = UrlSecurityValidator.sanitizeVideoId(videoId) ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingComments = true) }
            repository.getComments(safeId)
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

    fun loadMoreComments() {
        val next = _uiState.value.commentsNextPage ?: return
        if (_uiState.value.isLoadingMoreComments) return
        val safeId = currentVideoId
        if (safeId.isBlank()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMoreComments = true) }
            repository.getComments(safeId, next)
                .onSuccess { result ->
                    _uiState.update { state ->
                        val existingIds = state.comments.map { it.commentId }.toSet()
                        state.copy(
                            comments = state.comments + result.comments.filterNot { it.commentId in existingIds },
                            commentsNextPage = result.nextpage,
                            isLoadingMoreComments = false
                        )
                    }
                }
                .onFailure {
                    _uiState.update { it.copy(isLoadingMoreComments = false) }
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
        playbackSession.isPlaying = false
        if (PlaybackSession.onExternalStop != null) PlaybackSession.onExternalStop = null
        PlayerService.stop(context)
        saveWatchHistoryOnExit()
        dubSyncJob?.cancel()
        dubbingPollJob?.cancel()
        sponsorCheckJob?.cancel()
        player.removeListener(playerListener)
        player.release()
        dubPlayer.release()
        super.onCleared()
    }

    companion object {
        const val DOWNLOAD_AUDIO = "audio"
        private const val MAX_EXPIRED_URL_RELOADS = 2
        private const val USER_AGENT =
            "Mozilla/5.0 (Android 14; Mobile; rv:126.0) Gecko/126.0 Firefox/126.0"
    }
}
