package dev.streamflow.android.data.api

import dev.streamflow.android.data.model.DubbingJobRequest
import dev.streamflow.android.data.model.DubbingJobResponse
import retrofit2.http.*

/**
 * Contract for the external Dubbing & Contextual Translation backend pipeline.
 * Absolute per-request URLs are passed via [Url] after strict HTTPS validation.
 */
interface DubbingApiService {

    @POST
    suspend fun createDubbingJob(
        @Url url: String,
        @Header("Authorization") authHeader: String?,
        @Body request: DubbingJobRequest
    ): DubbingJobResponse

    @GET
    suspend fun getDubbingJob(
        @Url url: String,
        @Header("Authorization") authHeader: String?
    ): DubbingJobResponse

    @DELETE
    suspend fun cancelDubbingJob(
        @Url url: String,
        @Header("Authorization") authHeader: String?
    )
}
