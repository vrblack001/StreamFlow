package dev.streamflow.android.data.repository

import dev.streamflow.android.data.api.DubbingApiService
import dev.streamflow.android.data.model.DubbingJobRequest
import dev.streamflow.android.data.model.DubbingJobResponse
import dev.streamflow.android.utils.DynamicHostManager
import dev.streamflow.android.utils.PreferencesManager
import dev.streamflow.android.utils.UrlSecurityValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Coordinates dubbing jobs with the user's configured HTTPS Dubbing Backend.
 * Validates job IDs (anti-IDOR/path-injection) and validates returned CDN media URLs (anti-SSRF).
 */
@Singleton
class DubbingRepository @Inject constructor(
    private val dubbingApi: DubbingApiService,
    private val prefs: PreferencesManager,
    private val hostManager: DynamicHostManager
) {
    private val jobIdRegex = Regex("^[A-Za-z0-9_-]{8,64}$")

    suspend fun isServerConfigured(): Boolean =
        UrlSecurityValidator.normalizeSafeBaseUrl(prefs.dubbingServerUrl.first()) != null

    suspend fun startDubbing(videoId: String, targetLang: String): Result<DubbingJobResponse> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeVideoId = UrlSecurityValidator.sanitizeVideoId(videoId)
                    ?: throw IllegalArgumentException("Invalid video ID")
                val serverUrl = UrlSecurityValidator.normalizeSafeBaseUrl(prefs.dubbingServerUrl.first())
                    ?: throw IllegalStateException("DUBBING_SERVER_NOT_CONFIGURED")

                hostManager.setDubbingBaseUrl(serverUrl)
                val token = prefs.getDubbingToken()?.let { "Bearer $it" }
                val response = dubbingApi.createDubbingJob(
                    authHeader = token,
                    request = DubbingJobRequest(
                        videoId = safeVideoId,
                        targetLang = targetLang,
                        includeDucking = true,
                        generateSubtitles = true
                    )
                )
                sanitizeJobResponse(response)
            }
        }

    suspend fun getJobStatus(jobId: String): Result<DubbingJobResponse> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(jobIdRegex.matches(jobId)) { "Invalid job ID format" }
                val serverUrl = UrlSecurityValidator.normalizeSafeBaseUrl(prefs.dubbingServerUrl.first())
                    ?: throw IllegalStateException("DUBBING_SERVER_NOT_CONFIGURED")
                hostManager.setDubbingBaseUrl(serverUrl)
                val token = prefs.getDubbingToken()?.let { "Bearer $it" }
                sanitizeJobResponse(dubbingApi.getDubbingJob(token, jobId))
            }
        }

    suspend fun cancelJob(jobId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(jobIdRegex.matches(jobId)) { "Invalid job ID format" }
            val serverUrl = UrlSecurityValidator.normalizeSafeBaseUrl(prefs.dubbingServerUrl.first())
                ?: return@runCatching
            hostManager.setDubbingBaseUrl(serverUrl)
            val token = prefs.getDubbingToken()?.let { "Bearer $it" }
            dubbingApi.cancelDubbingJob(token, jobId)
        }
    }

    private fun sanitizeJobResponse(res: DubbingJobResponse): DubbingJobResponse = res.copy(
        dubbedAudioUrl = res.dubbedAudioUrl?.takeIf { UrlSecurityValidator.isSafeHttpsUrl(it) },
        subtitleVttUrl = res.subtitleVttUrl?.takeIf { UrlSecurityValidator.isSafeHttpsUrl(it) }
    )
}
