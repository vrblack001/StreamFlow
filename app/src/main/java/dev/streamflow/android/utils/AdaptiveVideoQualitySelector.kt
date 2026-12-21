package dev.streamflow.android.utils

import dev.streamflow.android.data.model.VideoStream

/**
 * Selects a conservative fixed-stream fallback using Media3's measured bitrate.
 * HLS/DASH manifests remain preferred because Media3 can adapt those continuously.
 */
object AdaptiveVideoQualitySelector {
    private const val SAFETY_FACTOR = 0.65

    fun choose(streams: List<VideoStream>, measuredBitrateBps: Long): VideoStream? {
        val candidates = streams.filter { it.url.isNotBlank() }
        if (candidates.isEmpty()) return null

        val budget = measuredBitrateBps.takeIf { it > 0 }
            ?.times(SAFETY_FACTOR)
            ?.toLong()
        val suitable = budget?.let { limit ->
            candidates.filter { estimatedBitrate(it) <= limit }
        }.orEmpty()
        val selectionPool = suitable.ifEmpty {
            candidates.minByOrNull(::estimatedBitrate)?.let(::listOf).orEmpty()
        }

        return selectionPool.maxWithOrNull(
            compareBy<VideoStream> { it.height.takeIf { height -> height > 0 } ?: qualityHeight(it.quality) }
                .thenBy(::estimatedBitrate)
        )
    }

    private fun estimatedBitrate(stream: VideoStream): Long =
        stream.bitrate.takeIf { it > 0 }?.toLong() ?: when {
            stream.height >= 2160 || stream.quality.contains("2160") -> 16_000_000L
            stream.height >= 1440 || stream.quality.contains("1440") -> 8_000_000L
            stream.height >= 1080 || stream.quality.contains("1080") -> 5_000_000L
            stream.height >= 720 || stream.quality.contains("720") -> 3_000_000L
            stream.height >= 480 || stream.quality.contains("480") -> 1_500_000L
            stream.height >= 360 || stream.quality.contains("360") -> 900_000L
            stream.height >= 240 || stream.quality.contains("240") -> 500_000L
            else -> 300_000L
        }

    private fun qualityHeight(quality: String): Int =
        Regex("(\\d{3,4})").find(quality)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
}
