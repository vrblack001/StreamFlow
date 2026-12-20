package dev.streamflow.android.data.api

import dev.streamflow.android.data.model.DubbingJobRequest
import dev.streamflow.android.data.model.DubbingJobResponse
import dev.streamflow.android.data.model.PresignedUploadRequest
import dev.streamflow.android.data.model.PresignedUploadResponse
import retrofit2.http.*

/**
 * Contract for the external Dubbing & Contextual Translation backend pipeline:
 * 1. Validate video duration/size/format & rate limits
 * 2. Presigned upload or allowlisted media fetch
 * 3. ASR -> SRT/VTT timestamps
 * 4. Prompt-injection-isolated contextual translation
 * 5. TTS voice synthesis + time alignment
 * 6. Sidechain audio ducking / dual-track output
 * 7. Signed CDN URLs + automatic temp file TTL cleanup
 */
interface DubbingApiService {

    @POST("v1/dub/jobs")
    suspend fun createDubbingJob(
        @Header("Authorization") authHeader: String?,
        @Body request: DubbingJobRequest
    ): DubbingJobResponse

    @GET("v1/dub/jobs/{jobId}")
    suspend fun getDubbingJob(
        @Header("Authorization") authHeader: String?,
        @Path("jobId") jobId: String
    ): DubbingJobResponse

    @DELETE("v1/dub/jobs/{jobId}")
    suspend fun cancelDubbingJob(
        @Header("Authorization") authHeader: String?,
        @Path("jobId") jobId: String
    )

    @POST("v1/dub/presign")
    suspend fun requestPresignedUpload(
        @Header("Authorization") authHeader: String?,
        @Body request: PresignedUploadRequest
    ): PresignedUploadResponse
}
