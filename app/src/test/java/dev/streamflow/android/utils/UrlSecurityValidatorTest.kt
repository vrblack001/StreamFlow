package dev.streamflow.android.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class UrlSecurityValidatorTest {

    @Test
    fun `video id extraction accepts common url forms`() {
        assertEquals("dQw4w9WgXcQ", UrlSecurityValidator.sanitizeVideoId("dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", UrlSecurityValidator.sanitizeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", UrlSecurityValidator.sanitizeVideoId("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", UrlSecurityValidator.sanitizeVideoId("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
        assertNull(UrlSecurityValidator.sanitizeVideoId("../../etc/passwd"))
        assertNull(UrlSecurityValidator.sanitizeVideoId(""))
    }

    @Test
    fun `custom video deep link extracts only one valid id parameter`() {
        assertEquals(
            "dQw4w9WgXcQ",
            UrlSecurityValidator.sanitizeStreamFlowVideoLink("streamflow://video?id=dQw4w9WgXcQ")
        )
        assertNull(
            UrlSecurityValidator.sanitizeStreamFlowVideoLink(
                "streamflow://video?id=dQw4w9WgXcQ&id=aaaaaaaaaaa"
            )
        )
        assertNull(
            UrlSecurityValidator.sanitizeStreamFlowVideoLink("streamflow://other?id=dQw4w9WgXcQ")
        )
    }

    @Test
    fun `channel id validation supports handles and rejects traversal`() {
        assertEquals("@handle_1", UrlSecurityValidator.sanitizeChannelId("@handle_1"))
        assertEquals(
            "UCxxxxxxxxxxxxxxxxxxxxxx",
            UrlSecurityValidator.sanitizeChannelId("https://www.youtube.com/channel/UCxxxxxxxxxxxxxxxxxxxxxx")
        )
        assertNull(UrlSecurityValidator.sanitizeChannelId("../bad"))
    }

    @Test
    fun `unsafe urls are rejected`() {
        assertTrue(UrlSecurityValidator.isSafeHttpsSyntax("https://pipedapi.ducks.party/streams/abc"))
        assertFalse(UrlSecurityValidator.isSafeHttpsSyntax("http://pipedapi.ducks.party/"))
        assertFalse(UrlSecurityValidator.isSafeHttpsSyntax("https://user:pass@example.com/"))
        assertFalse(UrlSecurityValidator.isSafeHttpsSyntax("https://localhost/"))
        assertFalse(UrlSecurityValidator.isSafeHttpsSyntax("https://192.168.1.5/"))
        assertFalse(UrlSecurityValidator.isSafeHttpsSyntax("https://10.0.0.1/"))
        assertFalse(UrlSecurityValidator.isSafeHttpsSyntax("file:///etc/passwd"))
        assertNull(UrlSecurityValidator.normalizeSafeBaseUrl("http://example.com/"))
        assertEquals("https://pipedapi.ducks.party/", UrlSecurityValidator.normalizeSafeBaseUrl("https://pipedapi.ducks.party"))
    }

    @Test
    fun `file name sanitization strips traversal characters`() {
        val safe = UrlSecurityValidator.sanitizeFileName("../../evil name", "mp4")
        assertFalse(safe.contains("/"))
        assertFalse(safe.contains(".."))
        assertTrue(safe.endsWith(".mp4"))

        val dir = File(System.getProperty("java.io.tmpdir"), "sf_test_dir").apply { mkdirs() }
        val resolved = UrlSecurityValidator.resolveSafeChildFile(dir, safe)
        assertEquals(dir.canonicalPath, resolved.parentFile!!.canonicalPath)
    }

    @Test
    fun `media header validation recognizes real containers`() {
        val mp4 = byteArrayOf(0, 0, 0, 0x20, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte())
        val webm = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte())
        val html = "<html>".toByteArray()
        assertTrue(UrlSecurityValidator.isValidMediaHeader(mp4))
        assertTrue(UrlSecurityValidator.isValidMediaHeader(webm))
        assertFalse(UrlSecurityValidator.isValidMediaHeader(html))
    }
}
