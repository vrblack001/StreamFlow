package dev.streamflow.android.data.repository

import dev.streamflow.android.data.api.DeArrowService
import dev.streamflow.android.data.api.PipedApiService
import dev.streamflow.android.data.api.ReturnYouTubeDislikeService
import dev.streamflow.android.data.api.SponsorBlockService
import dev.streamflow.android.data.api.SubscriptionItem
import dev.streamflow.android.data.model.*
import dev.streamflow.android.data.network.DirectYouTubeExtractor
import dev.streamflow.android.utils.PreferencesManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * VideoRepository: single source of truth for video data.
 * Supports:
 * 1. Direct YouTube mode (via NewPipeExtractor v0.27.1)
 * 2. Auto mode (Direct YouTube first, with seamless fallback to Piped)
 * 3. Piped mode (Piped instance proxy)
 */
@Singleton
class VideoRepository @Inject constructor(
    private val piped: PipedApiService,
    private val directExtractor: DirectYouTubeExtractor,
    private val sponsorBlock: SponsorBlockService,
    private val ryd: ReturnYouTubeDislikeService,
    private val deArrow: DeArrowService,
    private val prefs: PreferencesManager
) {

    // ── Stream ──────────────────────────────────────────────────────────
    suspend fun getStream(videoId: String): Result<StreamResponse> = withContext(Dispatchers.IO) {
        val mode = prefs.sourceMode.first()
        when (mode) {
            "piped" -> {
                runCatching { piped.getStreams(videoId) }
            }
            "auto" -> {
                // Try direct YouTube first, fallback to Piped
                val directResult = directExtractor.getStream(videoId)
                if (directResult.isSuccess) {
                    directResult
                } else {
                    runCatching { piped.getStreams(videoId) }
                }
            }
            else -> { // "direct" - Direct from YouTube (recommended)
                val directResult = directExtractor.getStream(videoId)
                if (directResult.isSuccess) {
                    directResult
                } else {
                    // Fallback to Piped if direct extraction encounters temporary bot check
                    runCatching { piped.getStreams(videoId) }
                }
            }
        }
    }

    suspend fun getSponsorSegments(videoId: String): Result<List<SponsorSegment>> =
        withContext(Dispatchers.IO) {
            runCatching { sponsorBlock.getSegments(videoId) }
        }

    suspend fun getDislikeCount(videoId: String): Result<RydResponse> =
        withContext(Dispatchers.IO) {
            runCatching { ryd.getVotes(videoId) }
        }

    suspend fun getDeArrow(videoId: String): Result<DeArrowResponse> =
        withContext(Dispatchers.IO) {
            runCatching { deArrow.getBranding(videoId) }
        }

    // ── Trending ────────────────────────────────────────────────────────
    suspend fun getTrending(region: String = "US"): Result<List<StreamItem>> =
        withContext(Dispatchers.IO) {
            val mode = prefs.sourceMode.first()
            if (mode == "piped") {
                runCatching { piped.getTrending(region) }
            } else {
                val direct = directExtractor.getTrending()
                if (direct.isSuccess && direct.getOrNull()?.isNotEmpty() == true) {
                    direct
                } else {
                    runCatching { piped.getTrending(region) }
                }
            }
        }

    // ── Search ──────────────────────────────────────────────────────────
    suspend fun search(
        query: String,
        filter: String = "all",
        nextpage: String? = null
    ): Result<SearchResult> = withContext(Dispatchers.IO) {
        val mode = prefs.sourceMode.first()
        if (mode == "piped") {
            runCatching {
                if (nextpage != null) {
                    piped.searchNextPage(query, filter, nextpage)
                } else {
                    piped.search(query, filter)
                }
            }
        } else {
            val direct = directExtractor.search(query, filter, nextpage)
            if (direct.isSuccess) {
                direct
            } else {
                runCatching {
                    if (nextpage != null) {
                        piped.searchNextPage(query, filter, nextpage)
                    } else {
                        piped.search(query, filter)
                    }
                }
            }
        }
    }

    suspend fun getSearchSuggestions(query: String): Result<List<String>> =
        withContext(Dispatchers.IO) {
            val direct = directExtractor.getSuggestions(query)
            if (direct.isSuccess && direct.getOrNull()?.isNotEmpty() == true) {
                direct
            } else {
                runCatching { piped.getSearchSuggestions(query) }
            }
        }

    // ── Channel ─────────────────────────────────────────────────────────
    suspend fun getChannel(channelId: String): Result<Channel> =
        withContext(Dispatchers.IO) {
            val direct = directExtractor.getChannel(channelId)
            if (direct.isSuccess) {
                direct
            } else {
                runCatching { piped.getChannel(channelId) }
            }
        }

    suspend fun getChannelNextPage(channelId: String, nextpage: String): Result<Channel> =
        withContext(Dispatchers.IO) {
            runCatching { piped.getChannelNextPage(channelId, nextpage) }
        }

    // ── Playlist ────────────────────────────────────────────────────────
    suspend fun getPlaylist(playlistId: String): Result<PlaylistResponse> =
        withContext(Dispatchers.IO) {
            val direct = directExtractor.getPlaylist(playlistId)
            if (direct.isSuccess) {
                direct
            } else {
                runCatching { piped.getPlaylist(playlistId) }
            }
        }

    // ── Comments ────────────────────────────────────────────────────────
    suspend fun getComments(videoId: String, nextPage: String? = null): Result<CommentsResponse> =
        withContext(Dispatchers.IO) {
            val direct = directExtractor.getComments(videoId, nextPage)
            if (direct.isSuccess) {
                direct
            } else {
                runCatching {
                    if (nextPage != null) piped.getCommentsNextPage(videoId, nextPage)
                    else piped.getComments(videoId)
                }
            }
        }

    // ── Feed / Subscriptions (Piped Account) ─────────────────────────────
    suspend fun getFeed(authToken: String): Result<List<StreamItem>> =
        withContext(Dispatchers.IO) {
            runCatching { piped.getFeed(authToken) }
        }

    suspend fun getSubscriptions(authToken: String): Result<List<SubscriptionItem>> =
        withContext(Dispatchers.IO) {
            runCatching { piped.getSubscriptions(authToken) }
        }
}
