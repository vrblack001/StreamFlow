package dev.streamflow.android.data.network

import dev.streamflow.android.data.model.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.kiosk.KioskInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.YoutubeService
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Direct YouTube Extractor Engine powered by NewPipeExtractor v0.27.1.
 * Fetches streams, trending feeds, searches, comments, and channels directly
 * from YouTube without depending on any external Piped server.
 */
@Singleton
class DirectYouTubeExtractor @Inject constructor() {

    private val youtube: YoutubeService get() = ServiceList.YouTube

    /**
     * Fetch complete video streams, audio streams, HLS, DASH, subtitles, and chapters
     * directly from YouTube.
     */
    suspend fun getStream(videoId: String): Result<StreamResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://www.youtube.com/watch?v=$videoId"
            val info = StreamInfo.getInfo(youtube, url)

            // Convert video streams
            val videoStreams = info.videoStreams.map { vs ->
                VideoStream(
                    url = vs.url ?: "",
                    quality = vs.resolution ?: vs.quality ?: "",
                    mimeType = vs.format?.mimeType ?: "video/mp4",
                    codec = vs.codec ?: "",
                    videoOnly = vs.isVideoOnly,
                    width = vs.width,
                    height = vs.height,
                    fps = vs.fps,
                    bitrate = vs.bitrate
                )
            }

            // Convert video-only streams (for adaptive DASH/ExoPlayer multiplexing)
            val videoOnlyStreams = info.videoOnlyStreams.map { vs ->
                VideoStream(
                    url = vs.url ?: "",
                    quality = vs.resolution ?: vs.quality ?: "",
                    mimeType = vs.format?.mimeType ?: "video/mp4",
                    codec = vs.codec ?: "",
                    videoOnly = true,
                    width = vs.width,
                    height = vs.height,
                    fps = vs.fps,
                    bitrate = vs.bitrate
                )
            }

            // Convert audio streams
            val audioStreams = info.audioStreams.map { asStream ->
                AudioStream(
                    url = asStream.url ?: "",
                    format = asStream.format?.name ?: "m4a",
                    quality = asStream.quality ?: "${asStream.bitrate / 1000}kbps",
                    mimeType = asStream.format?.mimeType ?: "audio/mp4",
                    codec = asStream.codec ?: "",
                    bitrate = asStream.bitrate
                )
            }

            // Related streams
            val relatedItems = info.relatedStreams.mapNotNull { item ->
                when (item) {
                    is StreamInfoItem -> StreamItem(
                        url = item.url ?: "",
                        type = "stream",
                        title = item.name ?: "",
                        thumbnail = item.thumbnails.maxByOrNull { it.height }?.url ?: "",
                        uploaderName = item.uploaderName ?: "",
                        uploaderUrl = item.uploaderUrl ?: "",
                        uploaderAvatar = item.uploaderAvatars.firstOrNull()?.url,
                        uploaderVerified = item.isUploaderVerified,
                        duration = item.duration,
                        views = item.viewCount,
                        uploaded = item.uploadDate?.date()?.timeInMillis?.let { it / 1000 } ?: 0L,
                        uploadedDate = item.textualUploadDate,
                        shortDescription = item.shortDescription,
                        isShort = item.duration in 1..60
                    )
                    else -> null
                }
            }

            // Subtitles
            val subtitles = info.subtitles.map { sub ->
                Subtitle(
                    url = sub.url ?: "",
                    mimeType = sub.format?.mimeType ?: "text/vtt",
                    name = sub.languageTag ?: sub.displayLanguageName ?: "",
                    code = sub.languageTag ?: "",
                    autoGenerated = sub.isAutoGenerated
                )
            }

            // Chapters / Segments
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
                dislikes = info.dislikeCount,
                hls = info.hlsUrl,
                dash = info.dashMpdUrl,
                videoStreams = if (videoStreams.isNotEmpty()) videoStreams else videoOnlyStreams,
                audioStreams = audioStreams,
                relatedStreams = relatedItems,
                chapters = chapters,
                subtitles = subtitles,
                livestream = info.streamType == StreamInfo.StreamType.LIVE_STREAM
            )
        }
    }

    /**
     * Get Trending / Kiosk videos directly from YouTube
     */
    suspend fun getTrending(): Result<List<StreamItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val kioskList = youtube.kioskList
            val extractor = kioskList.defaultKioskExtractor
            val kioskInfo = KioskInfo.getInfo(extractor)
            kioskInfo.relatedItems.map { item ->
                StreamItem(
                    url = item.url ?: "",
                    type = "stream",
                    title = item.name ?: "",
                    thumbnail = item.thumbnails.maxByOrNull { it.height }?.url ?: "",
                    uploaderName = item.uploaderName ?: "",
                    uploaderUrl = item.uploaderUrl ?: "",
                    uploaderAvatar = item.uploaderAvatars.firstOrNull()?.url,
                    uploaderVerified = item.isUploaderVerified,
                    duration = item.duration,
                    views = item.viewCount,
                    uploaded = item.uploadDate?.date()?.timeInMillis?.let { it / 1000 } ?: 0L,
                    uploadedDate = item.textualUploadDate,
                    shortDescription = item.shortDescription,
                    isShort = item.duration in 1..60
                )
            }
        }
    }

    /**
     * Search YouTube directly
     */
    suspend fun search(
        query: String,
        filter: String = "all",
        pageUrl: String? = null
    ): Result<SearchResult> = withContext(Dispatchers.IO) {
        runCatching {
            val filterParam = when (filter) {
                "videos" -> YoutubeSearchQueryHandlerFactory.VIDEOS
                "channels" -> YoutubeSearchQueryHandlerFactory.CHANNELS
                "playlists" -> YoutubeSearchQueryHandlerFactory.PLAYLISTS
                "music_songs" -> YoutubeSearchQueryHandlerFactory.MUSIC_SONGS
                else -> YoutubeSearchQueryHandlerFactory.ALL
            }

            val searchInfo = if (pageUrl != null) {
                val page = Page(pageUrl)
                val more = SearchInfo.getMoreItems(youtube, youtube.getSearchExtractor(youtube.searchQHFactory.fromQuery(query, arrayOf(filterParam), "")), page)
                val items = more.items.mapNotNull { convertInfoItem(it) }
                return@runCatching SearchResult(
                    items = items,
                    nextpage = if (more.hasNextPage()) more.nextPage.url else null
                )
            } else {
                val handler = youtube.searchQHFactory.fromQuery(query, arrayOf(filterParam), "")
                val extractor = youtube.getSearchExtractor(handler)
                SearchInfo.getInfo(extractor)
            }

            val items = searchInfo.relatedItems.mapNotNull { convertInfoItem(it) }
            SearchResult(
                items = items,
                nextpage = if (searchInfo.hasNextPage()) searchInfo.nextPage?.url else null,
                suggestion = searchInfo.searchSuggestion,
                corrected = searchInfo.isCorrectedSearch
            )
        }
    }

    /**
     * Search suggestions directly from YouTube
     */
    suspend fun getSuggestions(query: String): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val extractor = youtube.suggestionExtractor
            extractor?.suggestionList(query) ?: emptyList()
        }
    }

    /**
     * Comments directly from YouTube
     */
    suspend fun getComments(videoId: String, nextPageUrl: String? = null): Result<CommentsResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val videoUrl = "https://www.youtube.com/watch?v=$videoId"
            val commentsInfo = if (nextPageUrl != null) {
                val page = Page(nextPageUrl)
                val more = CommentsInfo.getMoreItems(youtube, videoUrl, page)
                val converted = more.items.map { c ->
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
                return@runCatching CommentsResponse(
                    comments = converted,
                    nextpage = if (more.hasNextPage()) more.nextPage.url else null,
                    disabled = false
                )
            } else {
                CommentsInfo.getInfo(youtube, videoUrl)
            }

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

    /**
     * Channel info directly from YouTube
     */
    suspend fun getChannel(channelId: String): Result<Channel> = withContext(Dispatchers.IO) {
        runCatching {
            val channelUrl = if (channelId.startsWith("http")) channelId else "https://www.youtube.com/channel/$channelId"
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

    /**
     * Playlist info directly from YouTube
     */
    suspend fun getPlaylist(playlistId: String): Result<PlaylistResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val url = if (playlistId.startsWith("http")) playlistId else "https://www.youtube.com/playlist?list=$playlistId"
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
                videos = playlist.streamCount,
                relatedStreams = items,
                nextpage = if (playlist.hasNextPage()) playlist.nextPage?.url else null
            )
        }
    }

    private fun convertInfoItem(item: InfoItem): StreamItem? = when (item) {
        is StreamInfoItem -> StreamItem(
            url = item.url ?: "",
            type = "stream",
            title = item.name ?: "",
            thumbnail = item.thumbnails.maxByOrNull { it.height }?.url ?: "",
            uploaderName = item.uploaderName ?: "",
            uploaderUrl = item.uploaderUrl ?: "",
            uploaderAvatar = item.uploaderAvatars.firstOrNull()?.url,
            uploaderVerified = item.isUploaderVerified,
            duration = item.duration,
            views = item.viewCount,
            uploaded = item.uploadDate?.date()?.timeInMillis?.let { it / 1000 } ?: 0L,
            uploadedDate = item.textualUploadDate,
            shortDescription = item.shortDescription,
            isShort = item.duration in 1..60
        )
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
}
