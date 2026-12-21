package dev.streamflow.android.utils

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteModerationListTest {

    @Test
    fun matchesNormalizedKeywordAndExactIds() {
        val list = RemoteModerationList(
            keywords = setOf(ContentModeration.normalize("موسيقى")),
            channelIds = setOf("UC0123456789012345678901"),
            videoIds = setOf("abcdefghijk")
        )

        assertTrue(list.matches("موسيقى هادئة"))
        assertTrue(list.matches("Channel metadata", "UC0123456789012345678901"))
        assertTrue(list.matches("Video metadata", videoId = "abcdefghijk"))
        assertFalse(list.matches("Unrelated content", videoId = "abcdefghij1"))
    }
}
