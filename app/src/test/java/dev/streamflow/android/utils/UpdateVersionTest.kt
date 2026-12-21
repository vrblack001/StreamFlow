package dev.streamflow.android.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateVersionTest {
    @Test
    fun `normalizes tags and debug suffixes`() {
        assertEquals("2.3.1", UpdateVersion.normalize("v2.3.1"))
        assertEquals("2.3.1", UpdateVersion.normalize("V2.3.1-beta"))
        assertEquals("2.3.1", UpdateVersion.normalize("2.3.1-debug"))
    }

    @Test
    fun `compares semantic versions by numeric components`() {
        assertTrue(UpdateVersion.compare("2.3.1", "2.3.0") > 0)
        assertTrue(UpdateVersion.compare("2.10.0", "2.9.9") > 0)
        assertEquals(0, UpdateVersion.compare("2.3", "2.3.0"))
        assertTrue(UpdateVersion.compare("1.9.9", "2.0.0") < 0)
    }

    @Test
    fun `malformed components do not cause crashes`() {
        assertEquals(0, UpdateVersion.compare("latest", "unknown"))
    }
}
