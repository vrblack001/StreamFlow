package dev.streamflow.android.data.repository

import dev.streamflow.android.data.api.DeArrowService
import dev.streamflow.android.data.api.PipedApiService
import dev.streamflow.android.data.api.ReturnYouTubeDislikeService
import dev.streamflow.android.data.api.SponsorBlockService
import dev.streamflow.android.data.api.SubscriptionItem
import dev.streamflow.android.data.local.dao.BlockedChannelDao
import dev.streamflow.android.data.model.*
import dev.streamflow.android.data.network.DirectYouTubeExtractor
import dev.streamflow.android.utils.DynamicHostManager
import dev.streamflow.android.utils.PreferencesManager
import dev.streamflow.android.utils.UrlSecurityValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * VideoRepository: single source of truth for video data.
 * Features:
 * - Strict ID & URL sanitization before every external request
 * - Multi-instance Piped Failover with circuit breaker cooldown
 * - Local Islamic content moderation (hide Shorts, blocked channels, blocked keywords)
 */
@Singleton
class VideoRepository @Inject constructor(
    private val piped: PipedApiService,
    private val directExtractor: DirectYouTubeExtractor,
    private val sponsorBlock: SponsorBlockService,
    private val ryd: ReturnYouTubeDislikeService,
    private val deArrow: DeArrowService,
    private val blockedChannelDao: BlockedChannelDao,
    private val hostManager: DynamicHostManager,
    private val prefs: PreferencesManager
) {

    // ── Instance Failover Helper ──────────────────────────────────────────
    private suspend fun <T> callPipedWithFailover(block: suspend () -> T): Result<T> {
        val preferred = UrlSecurityValidator.normalizeSafeBaseUrl(prefs.pipedInstanceUrl.first())
            ?: PreferencesManager.DEFAULT_PIPED_URL

        val candidates = (listOf(preferred) + UrlSecurityValidator.TRUSTED_PIPED_PRESETS)
            .distinct()
            .filterNot { hostManager.isInCooldown(it) }
            .ifEmpty { listOf(preferred) }

        var lastError: Throwable? = null
        for (instanceUrl in candidates) {
            if (!hostManager.setPipedBaseUrl(instanceUrl)) continue
            val attempt = runCatching { block() }
            if (attempt.isSuccess) {
                hostManager.markInstanceHealthy(instanceUrl)
                return attempt
            } else {
                hostManager.markInstanceFailed(instanceUrl)
                lastError = attempt.exceptionOrNull()
            }
        }
        return Result.failure(lastError ?: IllegalStateException("All Piped instances failed"))
    }

    // ── Content Filtering Helper ──────────────────────────────────────────
    private suspend fun filterModeration(items: List<StreamItem>): List<StreamItem> {
        val hideShorts = prefs.hideShorts.first()
        val safeFilter = prefs.safeContentFilter.first()
        val blockedIds = blockedChannelDao.getBlockedChannelIds().first().toSet()
        val userKeywords = prefs.blockedKeywords.first()
            .split(",", "\n", "،")
            .map { it.trim().lowercase() }
            .filter { it.length >= 2 }

        val defaultBlockedTerms = if (safeFilter) DEFAULT_INAPPROPRIATE_TERMS else emptyList()
        val allBlockedTerms = (defaultBlockedTerms + userKeywords).distinct()

        return items.filter { item ->
            if (hideShorts && item.isShort) return@filter false
            val channelId = UrlSecurityValidator.sanitizeChannelId(item.uploaderUrl)
            if (channelId != null && channelId in blockedIds) return@filter false
            if (allBlockedTerms.isNotEmpty()) {
                val haystack = "${item.title} ${item.shortDescription.orEmpty()}".lowercase()
                if (allBlockedTerms.any { term -> haystack.contains(term) }) return@filter false
            }
            true
        }
    }

    // ── Stream ────────────────────────────────────────────────────────────
    suspend fun getStream(videoId: String): Result<StreamResponse> = withContext(Dispatchers.IO) {
        val safeId = UrlSecurityValidator.sanitizeVideoId(videoId)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid video ID"))

        val mode = prefs.sourceMode.first()
        val rawResult = when (mode) {
            "piped" -> callPipedWithFailover { piped.getStreams(safeId) }
            else -> {
                val directResult = directExtractor.getStream(safeId)
                if (directResult.isSuccess) directResult
                else callPipedWithFailover { piped.getStreams(safeId) }
            }
        }
        rawResult.map { stream ->
            stream.copy(relatedStreams = filterModeration(stream.relatedStreams))
        }
    }

    suspend fun getSponsorSegments(videoId: String): Result<List<SponsorSegment>> =
        withContext(Dispatchers.IO) {
            val safeId = UrlSecurityValidator.sanitizeVideoId(videoId)
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid video ID"))
            runCatching { sponsorBlock.getSegments(safeId) }
        }

    suspend fun getDislikeCount(videoId: String): Result<RydResponse> =
        withContext(Dispatchers.IO) {
            val safeId = UrlSecurityValidator.sanitizeVideoId(videoId)
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid video ID"))
            runCatching { ryd.getVotes(safeId) }
        }

    suspend fun getDeArrow(videoId: String): Result<DeArrowResponse> =
        withContext(Dispatchers.IO) {
            val safeId = UrlSecurityValidator.sanitizeVideoId(videoId)
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid video ID"))
            runCatching { deArrow.getBranding(safeId) }
        }

    // ── Trending ──────────────────────────────────────────────────────────
    suspend fun getTrending(region: String = "SA"): Result<List<StreamItem>> =
        withContext(Dispatchers.IO) {
            val safeRegion = region.uppercase().filter { it.isLetter() }.take(2).ifBlank { "SA" }
            val mode = prefs.sourceMode.first()
            val raw = if (mode == "piped") {
                callPipedWithFailover { piped.getTrending(safeRegion) }
            } else {
                val direct = directExtractor.getTrending()
                if (direct.isSuccess && direct.getOrNull()?.isNotEmpty() == true) {
                    direct
                } else {
                    callPipedWithFailover { piped.getTrending(safeRegion) }
                }
            }
            raw.map { filterModeration(it) }
        }

    // ── Search ────────────────────────────────────────────────────────────
    suspend fun search(
        query: String,
        filter: String = "all",
        nextpage: String? = null
    ): Result<SearchResult> = withContext(Dispatchers.IO) {
        val safeQuery = query.trim().take(120)
        if (safeQuery.isEmpty()) return@withContext Result.success(SearchResult())
        val safeFilter = if (filter in ALLOWED_FILTERS) filter else "all"

        val mode = prefs.sourceMode.first()
        val raw = if (mode == "piped") {
            callPipedWithFailover {
                if (nextpage != null) piped.searchNextPage(safeQuery, safeFilter, nextpage)
                else piped.search(safeQuery, safeFilter)
            }
        } else {
            val direct = directExtractor.search(safeQuery, safeFilter, nextpage)
            if (direct.isSuccess) {
                direct
            } else {
                callPipedWithFailover {
                    if (nextpage != null) piped.searchNextPage(safeQuery, safeFilter, nextpage)
                    else piped.search(safeQuery, safeFilter)
                }
            }
        }
        raw.map { res -> res.copy(items = filterModeration(res.items)) }
    }

    suspend fun getSearchSuggestions(query: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            val safeQuery = query.trim().take(80)
            if (safeQuery.isEmpty()) return@withContext Result.success(emptyList())
            val direct = directExtractor.getSuggestions(safeQuery)
            if (direct.isSuccess && direct.getOrNull()?.isNotEmpty() == true) {
                direct
            } else {
                callPipedWithFailover { piped.getSearchSuggestions(safeQuery) }
            }
        }

    // ── Channel ───────────────────────────────────────────────────────────
    suspend fun getChannel(channelId: String): Result<Channel> =
        withContext(Dispatchers.IO) {
            val safeChannelId = UrlSecurityValidator.sanitizeChannelId(channelId)
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid channel ID"))
            val direct = directExtractor.getChannel(safeChannelId)
            val raw = if (direct.isSuccess) direct else callPipedWithFailover { piped.getChannel(safeChannelId) }
            raw.map { ch -> ch.copy(relatedStreams = filterModeration(ch.relatedStreams)) }
        }

    suspend fun getChannelNextPage(channelId: String, nextpage: String): Result<Channel> =
        withContext(Dispatchers.IO) {
            val safeChannelId = UrlSecurityValidator.sanitizeChannelId(channelId)
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid channel ID"))
            callPipedWithFailover { piped.getChannelNextPage(safeChannelId, nextpage) }
                .map { ch -> ch.copy(relatedStreams = filterModeration(ch.relatedStreams)) }
        }

    // ── Playlist ──────────────────────────────────────────────────────────
    suspend fun getPlaylist(playlistId: String): Result<PlaylistResponse> =
        withContext(Dispatchers.IO) {
            val safeId = UrlSecurityValidator.sanitizePlaylistId(playlistId)
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid playlist ID"))
            val direct = directExtractor.getPlaylist(safeId)
            val raw = if (direct.isSuccess) direct else callPipedWithFailover { piped.getPlaylist(safeId) }
            raw.map { pl -> pl.copy(relatedStreams = filterModeration(pl.relatedStreams)) }
        }

    // ── Comments ──────────────────────────────────────────────────────────
    suspend fun getComments(videoId: String, nextPage: String? = null): Result<CommentsResponse> =
        withContext(Dispatchers.IO) {
            val safeId = UrlSecurityValidator.sanitizeVideoId(videoId)
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid video ID"))
            val direct = directExtractor.getComments(safeId, nextPage)
            if (direct.isSuccess) {
                direct
            } else {
                callPipedWithFailover {
                    if (nextPage != null) piped.getCommentsNextPage(safeId, nextPage)
                    else piped.getComments(safeId)
                }
            }
        }

    // ── Feed / Subscriptions (Piped Account via Authorization Header) ─────
    suspend fun getFeed(): Result<List<StreamItem>> =
        withContext(Dispatchers.IO) {
            val token = prefs.getPipedToken()
                ?: return@withContext Result.failure(IllegalStateException("Not logged in"))
            callPipedWithFailover { piped.getFeed("Bearer $token") }
                .map { filterModeration(it) }
        }

    suspend fun getSubscriptions(): Result<List<SubscriptionItem>> =
        withContext(Dispatchers.IO) {
            val token = prefs.getPipedToken()
                ?: return@withContext Result.failure(IllegalStateException("Not logged in"))
            callPipedWithFailover { piped.getSubscriptions("Bearer $token") }
        }

    companion object {
        private val ALLOWED_FILTERS = setOf("all", "videos", "channels", "playlists", "music_songs")
        private val DEFAULT_INAPPROPRIATE_TERMS = listOf(
            "nsfw", "18+", "onlyfans", "porn", "xxx", "gambling", "casino", "betting", "اباحي", "قمار", "رهانات"
        )
    }
}
