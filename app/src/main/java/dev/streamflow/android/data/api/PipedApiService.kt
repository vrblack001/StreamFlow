package dev.streamflow.android.data.api

import dev.streamflow.android.data.model.*
import retrofit2.http.*

/**
 * Piped REST API service.
 * Dynamic target instance URL is rewritten per-request by DynamicPipedHostInterceptor
 * to support instant instance failover without restarting the app.
 */
interface PipedApiService {

    @GET("streams/{videoId}")
    suspend fun getStreams(@Path("videoId") videoId: String): StreamResponse

    @GET("trending")
    suspend fun getTrending(@Query("region") region: String = "SA"): List<StreamItem>

    @GET("search")
    suspend fun search(
        @Query("q") query: String,
        @Query("filter") filter: String = "all",
        @Query("nextpage") nextpage: String? = null
    ): SearchResult

    @GET("nextpage/search")
    suspend fun searchNextPage(
        @Query("q") query: String,
        @Query("filter") filter: String = "all",
        @Query("nextpage") nextpage: String
    ): SearchResult

    @GET("channel/{channelId}")
    suspend fun getChannel(@Path("channelId") channelId: String): Channel

    @GET("nextpage/channel/{channelId}")
    suspend fun getChannelNextPage(
        @Path("channelId") channelId: String,
        @Query("nextpage") nextpage: String
    ): Channel

    @GET("playlists/{playlistId}")
    suspend fun getPlaylist(@Path("playlistId") playlistId: String): PlaylistResponse

    @GET("nextpage/playlists/{playlistId}")
    suspend fun getPlaylistNextPage(
        @Path("playlistId") playlistId: String,
        @Query("nextpage") nextpage: String
    ): PlaylistResponse

    @GET("comments/{videoId}")
    suspend fun getComments(@Path("videoId") videoId: String): CommentsResponse

    @GET("nextpage/comments/{videoId}")
    suspend fun getCommentsNextPage(
        @Path("videoId") videoId: String,
        @Query("nextpage") nextpage: String
    ): CommentsResponse

    @GET("suggestions")
    suspend fun getSearchSuggestions(@Query("query") query: String): List<String>

    // Authenticated endpoints pass token in Authorization header (never in URL query string)
    @POST("login")
    suspend fun login(@Body body: Map<String, String>): Map<String, String>

    @GET("feed")
    suspend fun getFeed(@Header("Authorization") authHeader: String): List<StreamItem>

    @GET("subscriptions")
    suspend fun getSubscriptions(@Header("Authorization") authHeader: String): List<SubscriptionItem>

    @POST("subscribe")
    suspend fun subscribe(
        @Header("Authorization") authHeader: String,
        @Body body: Map<String, String>
    )

    @POST("unsubscribe")
    suspend fun unsubscribe(
        @Header("Authorization") authHeader: String,
        @Body body: Map<String, String>
    )
}

data class SubscriptionItem(
    val url: String = "",
    val name: String = "",
    val avatar: String = "",
    val verified: Boolean = false,
    val description: String? = null
)
