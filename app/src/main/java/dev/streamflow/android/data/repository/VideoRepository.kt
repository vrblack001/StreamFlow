package dev.streamflow.android.data.repository

import dev.streamflow.android.data.api.DeArrowService
import dev.streamflow.android.data.api.PipedApiService
import dev.streamflow.android.data.api.ReturnYouTubeDislikeService
import dev.streamflow.android.data.api.SponsorBlockService
import dev.streamflow.android.data.api.SubscriptionItem
import dev.streamflow.android.data.local.dao.BlockedChannelDao
import dev.streamflow.android.data.local.dao.SubscriptionDao
import dev.streamflow.android.data.local.entity.LocalSubscriptionEntity
import dev.streamflow.android.data.model.*
import dev.streamflow.android.data.network.DirectYouTubeExtractor
import dev.streamflow.android.utils.ContentModeration
import dev.streamflow.android.utils.DynamicHostManager
import dev.streamflow.android.utils.PreferencesManager
import dev.streamflow.android.utils.RemoteModerationListManager
import dev.streamflow.android.utils.UrlSecurityValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** Thrown when an item or query is rejected by the local moderation settings. */
class ContentBlockedException(message: String = "Blocked by moderation settings") : Exception(message)

/** Authenticated Piped session bound to the instance that issued the token. */
data class PipedSession(
    val token: String,
    val instanceUrl: String
)

/**
 * VideoRepository: single source of truth for video data.
 * Features:
 * - Strict ID & URL sanitization before every external request
 * - Per-request Piped instance URLs with multi-instance failover + circuit breaker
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
    private val subscriptionDao: SubscriptionDao,
    private val hostManager: DynamicHostManager,
    private val prefs: PreferencesManager,
    private val remoteModerationLists: RemoteModerationListManager
) {

    private fun endpoint(baseUrl: String, path: String): String =
        baseUrl.trimEnd('/') + "/" + path.trimStart('/')

    // ── Instance Failover Helper ──────────────────────────────────────────
    /**
     * Routes each request to an absolute validated instance URL supplied to
     * [block]. There is no shared mutable host, so concurrent requests cannot
     * hijack each other's target instance.
     *
     * @param allowFailover when false (authenticated requests) the bearer token
     * is ONLY ever sent to the user's preferred instance — never leaked to
     * third-party public Piped instances during failover.
     */
    private suspend fun <T> callPipedWithFailover(
        allowFailover: Boolean = true,
        block: suspend (instanceUrl: String) -> T
    ): Result<T> {
        val preferred = UrlSecurityValidator.normalizeSafeBaseUrl(prefs.pipedInstanceUrl.first())
            ?: PreferencesManager.DEFAULT_PIPED_URL

        val candidates = if (!allowFailover) {
            listOf(preferred)
        } else {
            (listOf(preferred) + UrlSecurityValidator.TRUSTED_PIPED_PRESETS
                .mapNotNull { UrlSecurityValidator.normalizeSafeBaseUrl(it) })
                .distinct()
                .filterNot { hostManager.isInCooldown(it) }
                .ifEmpty { listOf(preferred) }
        }

        var lastError: Throwable? = null
        for (instanceUrl in candidates) {
            val attempt = runCatching { block(instanceUrl) }
            if (attempt.isSuccess) {
                hostManager.markInstanceHealthy(instanceUrl)
                return attempt
            } else {
                if (attempt.exceptionOrNull() is CancellationException) throw attempt.exceptionOrNull()!!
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
        val blockWomen = prefs.blockWomenContent.first()
        val blockMusic = prefs.blockMusicContent.first()
        val blockedIds = blockedChannelDao.getBlockedChannelIds().first().toSet()
        val remoteLists = remoteModerationLists.currentLists()
        val userKeywords = prefs.blockedKeywords.first()
            .split(",", "\n", "،")
            .map { ContentModeration.normalize(it) }
            .filter { it.length >= 2 }

        val defaultBlockedTerms = if (safeFilter) DEFAULT_INAPPROPRIATE_TERMS else emptyList()
        val allBlockedTerms = (defaultBlockedTerms.map { ContentModeration.normalize(it) } + userKeywords).distinct()

        return items.filter { item ->
            if (hideShorts && item.isShort) return@filter false
            val channelId = UrlSecurityValidator.sanitizeChannelId(item.uploaderUrl)
            if (channelId != null && channelId in blockedIds) return@filter false

            val haystack = ContentModeration.normalize(
                "${item.title} ${item.shortDescription.orEmpty()} ${item.uploaderName}"
            )
            if (allBlockedTerms.any { term -> term.isNotBlank() && haystack.contains(term) }) return@filter false
            if (blockMusic && ContentModeration.isMusicContent(item.title, item.shortDescription, item.uploaderName)) {
                return@filter false
            }
            if (blockWomen && ContentModeration.isWomenContent(item.title, item.shortDescription, item.uploaderName)) {
                return@filter false
            }
            if (remoteLists.women.matches(haystack, channelId, item.videoId) ||
                remoteLists.music.matches(haystack, channelId, item.videoId)
            ) return@filter false
            true
        }
    }

    private suspend fun filterSuggestions(suggestions: List<String>): List<String> {
        val blockWomen = prefs.blockWomenContent.first()
        val blockMusic = prefs.blockMusicContent.first()
        val remoteLists = remoteModerationLists.currentLists()
        if (!blockWomen && !blockMusic &&
            remoteLists.women.entryCount == 0 &&
            remoteLists.music.entryCount == 0
        ) return suggestions
        return suggestions.filterNot { suggestion ->
            ContentModeration.isBlockedText(suggestion, blockWomen, blockMusic) ||
                remoteLists.women.matches(suggestion) ||
                remoteLists.music.matches(suggestion)
        }
    }

    /**
     * Full moderation check for a single stream/channel/query. Used when the
     * user opens an item directly (deep link, history, playlist, search query)
     * so hidden content cannot be reached by bypassing the feed filters.
     */
    private suspend fun isBlockedByModeration(
        title: String,
        description: String,
        uploader: String,
        channelId: String? = null,
        videoId: String? = null
    ): Boolean {
        if (channelId != null) {
            val blockedIds = blockedChannelDao.getBlockedChannelIds().first()
            if (channelId in blockedIds) return true
        }
        val haystack = ContentModeration.normalize("$title $description $uploader")
        val safeFilter = prefs.safeContentFilter.first()
        val userKeywords = prefs.blockedKeywords.first()
            .split(",", "\n", "،")
            .map { ContentModeration.normalize(it) }
            .filter { it.length >= 2 }
        val blockedTerms = (if (safeFilter) {
            DEFAULT_INAPPROPRIATE_TERMS.map { ContentModeration.normalize(it) }
        } else emptyList()) + userKeywords
        if (blockedTerms.any { it.isNotBlank() && haystack.contains(it) }) return true

        val blockWomen = prefs.blockWomenContent.first()
        val blockMusic = prefs.blockMusicContent.first()
        val text = "$title $description $uploader"
        if (ContentModeration.isBlockedText(text, blockWomen, blockMusic)) return true
        val remoteLists = remoteModerationLists.currentLists()
        return remoteLists.women.matches(text, channelId, videoId) ||
            remoteLists.music.matches(text, channelId, videoId)
    }

    // ── Stream ────────────────────────────────────────────────────────────
    suspend fun getStream(videoId: String): Result<StreamResponse> = withContext(Dispatchers.IO) {
        val safeId = UrlSecurityValidator.sanitizeVideoId(videoId)
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid video ID"))

        val mode = prefs.sourceMode.first()
        val rawResult = when (mode) {
            "piped" -> callPipedWithFailover { base ->
                piped.getStreams(endpoint(base, "streams/$safeId"))
            }
            else -> {
                val directResult = directExtractor.getStream(safeId)
                if (directResult.isSuccess) directResult
                else callPipedWithFailover { base ->
                    piped.getStreams(endpoint(base, "streams/$safeId"))
                }
            }
        }
        rawResult.mapCatching { stream ->
            val channelId = UrlSecurityValidator.sanitizeChannelId(stream.uploaderUrl)
            if (isBlockedByModeration(stream.title, stream.description, stream.uploader, channelId, safeId)) {
                throw ContentBlockedException()
            }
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
                callPipedWithFailover { base ->
                    piped.getTrending(endpoint(base, "trending"), safeRegion)
                }
            } else {
                val direct = directExtractor.getTrending()
                if (direct.isSuccess && direct.getOrNull()?.isNotEmpty() == true) {
                    direct
                } else {
                    callPipedWithFailover { base ->
                        piped.getTrending(endpoint(base, "trending"), safeRegion)
                    }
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

        val blockWomen = prefs.blockWomenContent.first()
        val blockMusic = prefs.blockMusicContent.first()
        if (ContentModeration.isBlockedText(safeQuery, blockWomen, blockMusic) ||
            (safeFilter == "music_songs" && blockMusic)
        ) {
            return@withContext Result.failure(ContentBlockedException("Search blocked by moderation settings"))
        }

        val mode = prefs.sourceMode.first()
        val raw = if (mode == "piped") {
            callPipedWithFailover { base ->
                if (nextpage != null) {
                    piped.searchNextPage(
                        endpoint(base, "nextpage/search"),
                        safeQuery,
                        safeFilter,
                        nextpage
                    )
                } else {
                    piped.search(endpoint(base, "search"), safeQuery, safeFilter)
                }
            }
        } else {
            val direct = directExtractor.search(safeQuery, safeFilter, nextpage)
            val directUsable = direct.isSuccess && direct.getOrNull()?.let { res ->
                nextpage != null || res.items.isNotEmpty()
            } == true
            if (directUsable) {
                direct
            } else {
                callPipedWithFailover { base ->
                    if (nextpage != null) {
                        piped.searchNextPage(
                            endpoint(base, "nextpage/search"),
                            safeQuery,
                            safeFilter,
                            nextpage
                        )
                    } else {
                        piped.search(endpoint(base, "search"), safeQuery, safeFilter)
                    }
                }
            }
        }
        raw.map { res -> res.copy(items = filterModeration(res.items)) }
    }

    suspend fun getSearchSuggestions(query: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            val safeQuery = query.trim().take(80)
            if (safeQuery.isEmpty()) return@withContext Result.success(emptyList())
            callPipedWithFailover { base ->
                piped.getSearchSuggestions(endpoint(base, "suggestions"), safeQuery)
            }.map { filterSuggestions(it) }
        }

    // ── Channel ───────────────────────────────────────────────────────────
    suspend fun getChannel(channelId: String): Result<Channel> =
        withContext(Dispatchers.IO) {
            val safeChannelId = UrlSecurityValidator.sanitizeChannelId(channelId)
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid channel ID"))
            val mode = prefs.sourceMode.first()
            val raw = if (mode == "piped") {
                callPipedWithFailover { base ->
                    piped.getChannel(endpoint(base, "channel/$safeChannelId"))
                }
            } else {
                val direct = directExtractor.getChannel(safeChannelId)
                if (direct.isSuccess) {
                    val ch = direct.getOrThrow()
                    if (ch.relatedStreams.isEmpty()) {
                        // NewPipe channel extraction gives rich metadata but no video
                        // list; enrich it from Piped so the channel page is never empty.
                        val fallback = callPipedWithFailover { base ->
                            piped.getChannel(endpoint(base, "channel/$safeChannelId"))
                        }
                        fallback.fold(
                            onSuccess = { p -> Result.success(ch.copy(relatedStreams = p.relatedStreams, nextpage = p.nextpage)) },
                            onFailure = { Result.success(ch) }
                        )
                    } else direct
                } else {
                    callPipedWithFailover { base ->
                        piped.getChannel(endpoint(base, "channel/$safeChannelId"))
                    }
                }
            }
            raw.mapCatching { ch ->
                if (isBlockedByModeration(ch.name, ch.description, "", safeChannelId)) {
                    throw ContentBlockedException()
                }
                ch.copy(relatedStreams = filterModeration(ch.relatedStreams))
            }
        }

    suspend fun getChannelNextPage(channelId: String, nextpage: String): Result<Channel> =
        withContext(Dispatchers.IO) {
            val safeChannelId = UrlSecurityValidator.sanitizeChannelId(channelId)
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid channel ID"))
            callPipedWithFailover { base ->
                piped.getChannelNextPage(endpoint(base, "nextpage/channel/$safeChannelId"), nextpage)
            }.mapCatching { ch ->
                if (isBlockedByModeration(ch.name, ch.description, "", safeChannelId)) {
                    throw ContentBlockedException()
                }
                ch.copy(relatedStreams = filterModeration(ch.relatedStreams))
            }
        }

    // ── Playlist ──────────────────────────────────────────────────────────
    suspend fun getPlaylist(playlistId: String): Result<PlaylistResponse> =
        withContext(Dispatchers.IO) {
            val safeId = UrlSecurityValidator.sanitizePlaylistId(playlistId)
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid playlist ID"))
            val mode = prefs.sourceMode.first()
            val raw = if (mode == "piped") {
                callPipedWithFailover { base ->
                    piped.getPlaylist(endpoint(base, "playlists/$safeId"))
                }
            } else {
                val direct = directExtractor.getPlaylist(safeId)
                if (direct.isSuccess && direct.getOrNull()?.relatedStreams?.isNotEmpty() == true) direct
                else callPipedWithFailover { base ->
                    piped.getPlaylist(endpoint(base, "playlists/$safeId"))
                }
            }
            raw.map { pl -> pl.copy(relatedStreams = filterModeration(pl.relatedStreams)) }
        }

    // ── Comments ──────────────────────────────────────────────────────────
    suspend fun getComments(videoId: String, nextPage: String? = null): Result<CommentsResponse> =
        withContext(Dispatchers.IO) {
            val safeId = UrlSecurityValidator.sanitizeVideoId(videoId)
                ?: return@withContext Result.failure(IllegalArgumentException("Invalid video ID"))
            val mode = prefs.sourceMode.first()
            if (mode != "piped") {
                val direct = directExtractor.getComments(safeId, nextPage)
                if (direct.isSuccess) return@withContext direct
            }
            callPipedWithFailover { base ->
                if (nextPage != null) {
                    piped.getCommentsNextPage(endpoint(base, "nextpage/comments/$safeId"), nextPage)
                } else {
                    piped.getComments(endpoint(base, "comments/$safeId"))
                }
            }
        }

    // ── Account (Piped) ──────────────────────────────────────────────────
    /**
     * Authenticates against the user's preferred Piped instance only. The
     * password is sent exclusively over HTTPS to that instance and is not stored.
     * The returned session is bound to that instance so the token is never sent
     * to a different host if the user later switches instances.
     */
    suspend fun login(username: String, password: String): Result<PipedSession> =
        withContext(Dispatchers.IO) {
            val safeUser = username.trim().take(64)
            if (safeUser.isBlank() || password.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Empty credentials"))
            }
            val preferred = UrlSecurityValidator.normalizeSafeBaseUrl(prefs.pipedInstanceUrl.first())
                ?: return@withContext Result.failure(IllegalStateException("Invalid Piped instance"))
            runCatching {
                val response = piped.login(
                    endpoint(preferred, "login"),
                    mapOf("username" to safeUser, "password" to password)
                )
                val token = response["token"]?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException(response["error"]?.take(180) ?: "Login failed")
                PipedSession(token = token, instanceUrl = preferred)
            }
        }

    /** True when a Piped token for the currently selected instance is stored. */
    suspend fun isLoggedIn(): Boolean = prefs.getPipedToken() != null

    // ── Authenticated endpoints (preferred instance only) ────────────────
    suspend fun getFeed(): Result<List<StreamItem>> =
        withContext(Dispatchers.IO) {
            val token = prefs.getPipedToken()
                ?: return@withContext Result.failure(IllegalStateException("Not logged in"))
            callPipedWithFailover(allowFailover = false) { base ->
                piped.getFeed(endpoint(base, "feed"), "Bearer $token")
            }.mapCatching { filterModeration(it) }
        }

    suspend fun getSubscriptions(): Result<List<SubscriptionItem>> =
        withContext(Dispatchers.IO) {
            val token = prefs.getPipedToken()
                ?: return@withContext Result.failure(IllegalStateException("Not logged in"))
            callPipedWithFailover(allowFailover = false) { base ->
                piped.getSubscriptions(endpoint(base, "subscriptions"), "Bearer $token")
            }
        }

    /**
     * Imports the Piped account's subscriptions into the local subscription
     * table (idempotent, never deletes locally-added channels). Returns the
     * number of newly added channels.
     */
    suspend fun syncPipedSubscriptions(): Result<Int> {
        val remote = getSubscriptions()
        return remote.map { items ->
            var added = 0
            for (item in items) {
                val channelId = UrlSecurityValidator.sanitizeChannelId(item.url) ?: continue
                if (!subscriptionDao.isSubscribed(channelId).first()) {
                    subscriptionDao.insert(
                        LocalSubscriptionEntity(
                            channelId = channelId,
                            name = item.name.ifBlank { channelId },
                            avatarUrl = item.avatar,
                            verified = item.verified
                        )
                    )
                    added++
                }
            }
            added
        }
    }

    companion object {
        private val ALLOWED_FILTERS = setOf("all", "videos", "channels", "playlists", "music_songs")
        private val DEFAULT_INAPPROPRIATE_TERMS = listOf(
            "nsfw", "18+", "onlyfans", "porn", "xxx", "gambling", "casino", "betting", "اباحي", "قمار", "رهانات"
        )
    }
}
