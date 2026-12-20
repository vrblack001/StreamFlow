package dev.streamflow.android.data.api

import dev.streamflow.android.data.model.GitHubReleaseDto
import retrofit2.http.GET
import retrofit2.http.Headers

/**
 * Hardcoded trusted GitHub Releases API endpoint for in-app self-updates.
 */
interface GitHubReleaseService {

    @Headers("Accept: application/vnd.github+json")
    @GET("repos/vrblack001/StreamFlow/releases/latest")
    suspend fun getLatestRelease(): GitHubReleaseDto
}
