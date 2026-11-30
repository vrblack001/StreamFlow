package dev.streamflow.android.data.network

import dev.streamflow.android.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.services.youtube.YoutubeService
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Direct YouTube Extractor Engine powered by NewPipeExtractor.
 * Fetches streams, trending feeds, searches, comments, and channels directly
 * from YouTube without depending on any external Piped server.
 */
@Singleton
class DirectYouTubeExtractor @Inject constructor() {

    private val youtube: YoutubeService get() = ServiceList.YouTube

    // ─── Helpers ────────────────────────────────────────────────────────────

    private fun StreamInfoItem.toStreamItem(): StreamItem = StreamItem(
        url = url ?: "",
        type = "stream",
        title = name ?: "",
        thumbnail = thumbnails.maxByOrNull { it.height }?.url ?: "",
        uploaderName = uploaderName ?: "",
        uploaderUrl = uploaderUrl ?: "",
        uploaderAvatar = uploaderAvatars.firstOrNull()?.url,
        uploaderVerified = isUploaderVerified,
        duration = duration,
        views = viewCount,
        uploaded = textualUploadDate?.let { 0L } ?: 0L,
        uploadedDate = textualUploadDate,
        shortDescription = shortDescription,
        isShort = duration in 1..60
    )

    private fun convertInfoItem(item: InfoItem): StreamItem? = when (item) {
        is StreamInfoItem -> item.toStreamItem()
        is ChannelInfoItem -> StreamItem(
            url = item.url ?: "",
            type = "channel",
            title = item.name ?: "",
            thumbnail = item.thumbnails.firstOrNull()?.url ?: "",
            uploaderName = item.name ?: "",
            uploaderUrl = item.url ?: "",
            shortDescription = item.description
        )
        is PlaylistInfoItem -> StreamItem(
            url = item.url ?: "",
            type = "playlist",
            title = item.name ?: "",
            thumbnail = item.thumbnails.firstOrNull()?.url ?: "",
            uploaderName = item.uploaderName ?: "",
            uploaderUrl = item.uploaderUrl ?: ""
        )
        else -> null
    }

    // ─── Stream (Video) ──────────────────────────────────────────────────────

    suspend fun getStream(videoId: String): Result<StreamResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://www.youtube.com/watch?v=$videoId"
            val info = StreamInfo.getInfo(youtube, url)

            val videoStreams = info.videoStreams.map { vs ->
                VideoStream(
                    url = vs.url ?: "",
                    quality = vs.resolution ?: "",
                    mimeType = vs.format?.mimeType ?: "video/mp4",
                    codec = vs.codec ?: "",
                    videoOnly = vs.isVideoOnly,
                    width = vs.width,
                    height = vs.height,
                    fps = vs.fps,
                    bitrate = vs.bitrate
                )
            }

            val videoOnlyStreams = info.videoOnlyStreams.map { vs ->
                VideoStream(
                    url = vs.url ?: "",
                    quality = vs.resolution ?: "",
                    mimeType = vs.format?.mimeType ?: "video/mp4",
                    codec = vs.codec ?: "",
                    videoOnly = true,
                    width = vs.width,
                    height = vs.height,
                    fps = vs.fps,
                    bitrate = vs.bitrate
                )
            }

            val audioStreams = info.audioStreams.map { asStream ->
                AudioStream(
                    url = asStream.url ?: "",
                    format = asStream.format?.name ?: "m4a",
                    quality = "${asStream.averageBitrate / 1000}kbps",
                    mimeType = asStream.format?.mimeType ?: "audio/mp4",
                    codec = asStream.codec ?: "",
                    bitrate = asStream.averageBitrate
                )
            }

            val relatedItems = info.relatedStreams.mapNotNull { item ->
                when (item) {
                    is StreamInfoItem -> item.toStreamItem()
                    else -> null
                }
            }

            val subtitles = info.subtitles.map { sub ->
                Subtitle(
                    url = sub.url ?: "",
                    mimeType = sub.format?.mimeType ?: "text/vtt",
                    name = sub.displayLanguageName ?: sub.languageTag ?: "",
                    code = sub.languageTag ?: "",
                    autoGenerated = sub.isAutoGenerated
                )
            }

            val chapters = info.streamSegments.map { seg ->
                Chapter(
                    title = seg.title ?: "",
                    image = seg.previewUrl ?: "",
                    start = seg.startTimeSeconds.toLong()
                )
            }

            StreamResponse(
                title = info.name ?: "",
                description = info.description?.content ?: "",
                uploadDate = info.textualUploadDate ?: "",
                uploader = info.uploaderName ?: "",
                uploaderUrl = info.uploaderUrl ?: "",
                uploaderAvatar = info.uploaderAvatars.firstOrNull()?.url ?: "",
                uploaderVerified = info.isUploaderVerified,
                thumbnail = info.thumbnails.maxByOrNull { it.height }?.url ?: "",
                duration = info.duration,
                views = info.viewCount,
                likes = info.likeCount,
                dislikes = -1L,
                hls = info.hlsUrl,
                dash = info.dashMpdUrl,
                videoStreams = if (videoStreams.isNotEmpty()) videoStreams else videoOnlyStreams,
                audioStreams = audioStreams,
                relatedStreams = relatedItems,
                chapters = chapters,
                subtitles = subtitles,
                livestream = info.streamType.name == "LIVE_STREAM",
                proxyUrl = ""
            )
        }
    }

    // ─── Trending Feed ──────────────────────────────────────────────────────

    suspend fun getTrending(region: String = "SA"): Result<List<StreamItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val kioskList = youtube.kioskList
                val kioskId = kioskList.defaultKioskId
                val kiosk = KioskInfo.getInfo(youtube, kioskList.getListLinkHandlerFactoryByType(kioskId).fromId(kioskId).url)
                kiosk.relatedItems.mapNotNull { item ->
                    when (item) {
                        is StreamInfoItem -> item.toStreamItem()
                        else -> null
                    }
                }
            }
        }

    // ─── Search ─────────────────────────────────────────────────────────────

    suspend fun search(
        query: String,
        filter: String = "videos"
    ): Result<SearchResult> = withContext(Dispatchers.IO) {
        runCatching {
            val contentFilter = listOf(filter)
            val searchExtractor = youtube.getSearchExtractor(query, contentFilter, "")
            searchExtractor.fetchPage()
            val page = searchExtractor.initialPage
            SearchResult(
                items = page.items.mapNotNull { convertInfoItem(it) },
                nextpage = page.nextPage?.url,
                suggestion = searchExtractor.searchSuggestion,
                corrected = searchExtractor.isCorrectedSearch
            )
        }
    }

    suspend fun searchNextPage(
        query: String,
        filter: String = "videos",
        nextPageUrl: String
    ): Result<SearchResult> = withContext(Dispatchers.IO) {
        runCatching {
            val contentFilter = listOf(filter)
            val searchExtractor = youtube.getSearchExtractor(query, contentFilter, "")
            searchExtractor.fetchPage()
            val page = searchExtractor.getPage(Page(nextPageUrl))
            SearchResult(
                items = page.items.mapNotNull { convertInfoItem(it) },
                nextpage = page.nextPage?.url,
                suggestion = null,
                corrected = false
            )
        }
    }

    // ─── Comments ───────────────────────────────────────────────────────────

    suspend fun getComments(videoId: String): Result<CommentsResponse> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = "https://www.youtube.com/watch?v=$videoId"
                val commentsInfo = CommentsInfo.getInfo(youtube, url)
                val converted = commentsInfo.relatedItems.map { c ->
                    Comment(
                        author = c.uploaderName ?: "",
                        thumbnail = c.uploaderAvatars.firstOrNull()?.url ?: "",
                        commentId = c.commentId ?: "",
                        commentText = c.commentText?.content ?: "",
                        commentedTime = c.textualUploadDate ?: "",
                        likeCount = c.likeCount.toLong(),
                        replyCount = c.replyCount,
                        isPinned = c.isPinned,
                        isHearted = c.isHeartedByUploader,
                        isUploaderVerified = c.isUploaderVerified
                    )
                }
                CommentsResponse(
                    comments = converted,
                    nextpage = if (commentsInfo.hasNextPage()) commentsInfo.nextPage?.url else null,
                    disabled = commentsInfo.isCommentsDisabled
                )
            }
        }

    // ─── Channel ────────────────────────────────────────────────────────────

    suspend fun getChannel(channelId: String): Result<Channel> = withContext(Dispatchers.IO) {
        runCatching {
            val channelUrl = if (channelId.startsWith("http")) channelId
            else "https://www.youtube.com/channel/$channelId"
            val channelInfo = ChannelInfo.getInfo(youtube, channelUrl)
            Channel(
                id = channelId,
                name = channelInfo.name ?: "",
                avatarUrl = channelInfo.avatars.maxByOrNull { it.height }?.url ?: "",
                bannerUrl = channelInfo.banners.firstOrNull()?.url ?: "",
                description = channelInfo.description ?: "",
                subscriberCount = channelInfo.subscriberCount,
                verified = channelInfo.isVerified
            )
        }
    }

    // ─── Playlist ────────────────────────────────────────────────────────────

    suspend fun getPlaylist(playlistId: String): Result<PlaylistResponse> =
        withContext(Dispatchers.IO) {
            runCatching {
                val url = if (playlistId.startsWith("http")) playlistId
                else "https://www.youtube.com/playlist?list=$playlistId"
                val playlist = PlaylistInfo.getInfo(youtube, url)
                val items = playlist.relatedItems.map { item ->
                    StreamItem(
                        url = item.url ?: "",
                        type = "stream",
                        title = item.name ?: "",
                        thumbnail = item.thumbnails.maxByOrNull { it.height }?.url ?: "",
                        uploaderName = item.uploaderName ?: "",
                        uploaderUrl = item.uploaderUrl ?: "",
                        duration = item.duration,
                        views = item.viewCount
                    )
                }
                PlaylistResponse(
                    name = playlist.name ?: "",
                    thumbnailUrl = playlist.thumbnails.firstOrNull()?.url ?: "",
                    bannerUrl = playlist.banners.firstOrNull()?.url,
                    uploader = playlist.uploaderName ?: "",
                    uploaderUrl = playlist.uploaderUrl ?: "",
                    uploaderAvatar = playlist.uploaderAvatars.firstOrNull()?.url,
                    videos = playlist.streamCount.toLong(),
                    relatedStreams = items,
                    nextpage = if (playlist.hasNextPage()) playlist.nextPage?.url else null
                )
            }
        }
}
