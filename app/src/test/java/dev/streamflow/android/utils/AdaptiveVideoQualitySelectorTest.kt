package dev.streamflow.android.utils

import dev.streamflow.android.data.model.VideoStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdaptiveVideoQualitySelectorTest {
    private val streams = listOf(
        VideoStream(url = "https://example.com/240", quality = "240p", height = 240, bitrate = 400_000),
        VideoStream(url = "https://example.com/480", quality = "480p", height = 480, bitrate = 1_000_000),
        VideoStream(url = "https://example.com/1080", quality = "1080p", height = 1080, bitrate = 4_000_000)
    )

    @Test
    fun `chooses highest quality within conservative measured bandwidth budget`() {
        assertEquals(
            "480p",
            AdaptiveVideoQualitySelector.choose(streams, 2_000_000)?.quality
        )
        assertEquals(
            "1080p",
            AdaptiveVideoQualitySelector.choose(streams, 8_000_000)?.quality
        )
    }

    @Test
    fun `falls back to lowest quality when measured bandwidth is low`() {
        assertEquals(
            "240p",
            AdaptiveVideoQualitySelector.choose(streams, 300_000)?.quality
        )
        assertEquals(
            "240p",
            AdaptiveVideoQualitySelector.choose(streams, 0)?.quality
        )
    }

    @Test
    fun `returns null when no playable streams exist`() {
        assertNull(AdaptiveVideoQualitySelector.choose(emptyList(), 5_000_000))
    }
}
