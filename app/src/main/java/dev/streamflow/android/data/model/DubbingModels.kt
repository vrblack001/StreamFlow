package dev.streamflow.android.data.model

data class DubbingJobRequest(
    val videoId: String,
    val sourceLang: String = "auto",
    val targetLang: String = "ar",
    val includeDucking: Boolean = true,
    val generateSubtitles: Boolean = true
)

data class DubbingJobResponse(
    val jobId: String = "",
    val status: String = "queued", // queued | transcribing | translating | synthesizing | mixing | ready | failed
    val progress: Int = 0,
    val dubbedAudioUrl: String? = null,
    val subtitleVttUrl: String? = null,
    val errorMessage: String? = null
)

data class PresignedUploadRequest(
    val fileName: String,
    val contentType: String,
    val contentLengthBytes: Long
)

data class PresignedUploadResponse(
    val uploadUrl: String = "",
    val assetKey: String = "",
    val expiresInSeconds: Int = 300
)

enum class DubbingStage {
    IDLE,
    NOT_CONFIGURED,
    QUEUED,
    TRANSCRIBING,
    TRANSLATING,
    SYNTHESIZING,
    MIXING,
    READY,
    FAILED
}

enum class AudioTrackMode {
    ORIGINAL,
    DUBBED_MIXED,   // Dubbed track + ducked original background
    DUBBED_ONLY
}

data class DubbingState(
    val stage: DubbingStage = DubbingStage.IDLE,
    val progress: Int = 0,
    val jobId: String? = null,
    val dubbedAudioUrl: String? = null,
    val subtitleVttUrl: String? = null,
    val activeAudioMode: AudioTrackMode = AudioTrackMode.ORIGINAL,
    val subtitlesEnabled: Boolean = true,
    val error: String? = null
)
