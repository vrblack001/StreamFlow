package dev.streamflow.android.data.api

import dev.streamflow.android.data.model.*
import retrofit2.http.*

/**
 * Piped REST API service.
 *
 * Every endpoint receives an absolute, already-validated HTTPS URL via [Url]
 * so that each request is routed to its own Piped instance. This avoids
 * mutable global host state and guarantees that concurrent failover requests
 * (or authenticated requests carrying a Bearer token) can never be rewritten
 * to a different host.
 */
interface PipedApiService {

    @GET
    suspend fun getStreams(@Url url: String): StreamResponse

    @GET
    suspend fun getTrending(
        @Url url: String,
        @Query("region") region: String = "SA"
    ): List<StreamItem>

    @GET
    suspend fun search(
        @Url url: String,
        @Query("q") query: String,
        @Query("filter") filter: String = "all",
        @Query("nextpage") nextpage: String? = null
    ): SearchResult

    @GET
    suspend fun searchNextPage(
        @Url url: String,
        @Query("q") query: String,
        @Query("filter") filter: String = "all",
        @Query("nextpage") nextpage: String
    ): SearchResult

    @GET
    suspend fun getChannel(@Url url: String): Channel

    @GET
    suspend fun getChannelNextPage(
        @Url url: String,
        @Query("nextpage") nextpage: String
    ): Channel

    @GET
    suspend fun getPlaylist(@Url url: String): PlaylistResponse

    @GET
    suspend fun getComments(@Url url: String): CommentsResponse

    @GET
    suspend fun getCommentsNextPage(
        @Url url: String,
        @Query("nextpage") nextpage: String
    ): CommentsResponse

    @GET
    suspend fun getSearchSuggestions(
        @Url url: String,
        @Query("query") query: String
    ): List<String>

    // Authenticated endpoints pass token in Authorization header (never in URL query string)
    @POST
    suspend fun login(
        @Url url: String,
        @Body body: Map<String, String>
    ): Map<String, String>

    @GET
    suspend fun getFeed(
        @Url url: String,
        @Header("Authorization") authHeader: String
    ): List<StreamItem>

    @GET
    suspend fun getSubscriptions(
        @Url url: String,
        @Header("Authorization") authHeader: String
    ): List<SubscriptionItem>
}

data class SubscriptionItem(
    val url: String = "",
    val name: String = "",
    val avatar: String = "",
    val verified: Boolean = false,
    val description: String? = null
)
