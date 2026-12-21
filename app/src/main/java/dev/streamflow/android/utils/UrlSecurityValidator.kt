package dev.streamflow.android.utils

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.net.InetAddress
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Centralized URL, ID, file-path, and media-format security validator.
 * Prevents SSRF, DNS rebinding, cleartext downgrade, path traversal, and parameter injection.
 */
object UrlSecurityValidator {

    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
    private val CHANNEL_ID_REGEX = Regex("^(@[A-Za-z0-9._-]{3,50}|UC[A-Za-z0-9_-]{22}|[A-Za-z0-9_-]{10,64})$")
    private val PLAYLIST_ID_REGEX = Regex("^[A-Za-z0-9_-]{8,64}$")

    val TRUSTED_PIPED_PRESETS = listOf(
        "https://pipedapi.ducks.party/",
        "https://api.piped.private.coffee/"
    )

    /** Extract and strictly validate a 11-character video ID from a raw ID or URL. */
    fun sanitizeVideoId(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (VIDEO_ID_REGEX.matches(trimmed)) return trimmed
        return extractYouTubeVideoId(trimmed)?.takeIf { VIDEO_ID_REGEX.matches(it) }
    }

    /** Extract a video ID only from the app's registered `streamflow://video?id=...` link. */
    fun sanitizeStreamFlowVideoLink(raw: String?): String? {
        val uri = raw?.trim()?.let { runCatching { URI(it) }.getOrNull() } ?: return null
        if (!uri.scheme.equals("streamflow", ignoreCase = true) ||
            !uri.host.equals("video", ignoreCase = true)
        ) return null

        val query = uri.rawQuery ?: return null
        val encodedId = query.split('&')
            .singleOrNull { it.substringBefore('=') == "id" }
            ?.substringAfter('=', missingDelimiterValue = "")
            ?: return null
        val decodedId = runCatching {
            URLDecoder.decode(encodedId, StandardCharsets.UTF_8.name())
        }.getOrNull() ?: return null
        return sanitizeVideoId(decodedId)
    }

    /** Extract and strictly validate a channel ID or @handle. */
    fun sanitizeChannelId(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val candidate = raw.trim()
            .substringBefore("?")
            .substringBefore("#")
            .trimEnd('/')
            .substringAfterLast("/")
        return candidate.takeIf { CHANNEL_ID_REGEX.matches(it) }
    }

    /** Validate a playlist ID against safe characters only. */
    fun sanitizePlaylistId(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val candidate = raw.trim()
            .substringAfter("list=", raw.trim())
            .substringBefore("&")
            .substringAfterLast("/")
        return candidate.takeIf { PLAYLIST_ID_REGEX.matches(it) }
    }

    /** Validate an HTTPS URL string without blocking on DNS if caller is on main thread; checks syntactic host safety. */
    fun isSafeHttpsSyntax(rawUrl: String?): Boolean {
        val parsed = rawUrl?.trim()?.toHttpUrlOrNull() ?: return false
        return isSafeHttpUrlSyntax(parsed)
    }

    /** Full SSRF check including DNS resolution (must only run on background/network thread). */
    fun isSafeHttpsUrl(rawUrl: String?): Boolean {
        val parsed = rawUrl?.trim()?.toHttpUrlOrNull() ?: return false
        if (!isSafeHttpUrlSyntax(parsed)) return false
        return try {
            val addresses = InetAddress.getAllByName(parsed.host)
            addresses.isNotEmpty() && addresses.none { isRestrictedAddress(it) }
        } catch (_: Exception) {
            false
        }
    }

    fun isSafeHttpUrlSyntax(url: HttpUrl): Boolean {
        if (!url.isHttps) return false
        if (url.username.isNotEmpty() || url.password.isNotEmpty()) return false
        val host = url.host.lowercase()
        if (host.isBlank() || host == "localhost" || host.endsWith(".local") || host.endsWith(".internal")) {
            return false
        }
        // Reject raw private/loopback IP literals syntactically as well
        if (isIpLiteralRestricted(host)) return false
        return true
    }

    fun normalizeSafeBaseUrl(rawUrl: String?): String? {
        val parsed = rawUrl?.trim()?.toHttpUrlOrNull() ?: return null
        if (!isSafeHttpUrlSyntax(parsed)) return null
        val clean = parsed.newBuilder().query(null).fragment(null).build().toString()
        return if (clean.endsWith("/")) clean else "$clean/"
    }

    fun isRestrictedAddress(addr: InetAddress): Boolean =
        addr.isAnyLocalAddress ||
            addr.isLoopbackAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress ||
            isCarrierOrUniqueLocal(addr.address)

    private fun isCarrierOrUniqueLocal(bytes: ByteArray): Boolean = when (bytes.size) {
        4 -> (bytes[0].toInt() and 0xFF) == 100 && (bytes[1].toInt() and 0xC0) == 64
        16 -> (bytes[0].toInt() and 0xFE) == 0xFC
        else -> true
    }

    private fun isIpLiteralRestricted(host: String): Boolean {
        val ipv4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$").matchEntire(host)
        if (ipv4 != null) {
            val a = ipv4.groupValues[1].toIntOrNull() ?: return true
            val b = ipv4.groupValues[2].toIntOrNull() ?: return true
            return a == 0 || a == 10 || a == 127 ||
                (a == 169 && b == 254) ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 100 && b in 64..127) ||
                a >= 224
        }
        return host == "::1" || host.startsWith("fe80:") || host.startsWith("fc") || host.startsWith("fd")
    }

    /** Prevent path traversal when saving temporary/downloaded media files. */
    fun sanitizeFileName(rawName: String, extension: String): String {
        val cleanExt = extension.lowercase().filter { it.isLetterOrDigit() }.ifBlank { "bin" }
        val base = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('.', '_', ' ')
            .take(64)
            .ifBlank { "media_${System.currentTimeMillis()}" }
        return "$base.$cleanExt"
    }

    fun resolveSafeChildFile(baseDir: File, fileName: String): File {
        val candidate = File(baseDir, fileName)
        val baseCanonical = baseDir.canonicalPath
        val childCanonical = candidate.canonicalPath
        require(childCanonical.startsWith(baseCanonical + File.separator)) {
            "Unsafe path outside allowed directory"
        }
        return candidate
    }

    /** Verify media header magic bytes for MP4/M4A, WebM, Ogg, or WebVTT subtitles. */
    fun isValidMediaHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        // MP4/M4A: ....ftyp
        if (bytes.size >= 8 && bytes[4] == 'f'.code.toByte() && bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() && bytes[7] == 'p'.code.toByte()
        ) return true
        // WebM / EBML: 0x1A 0x45 0xDF 0xA3
        if (bytes[0] == 0x1A.toByte() && bytes[1] == 0x45.toByte() &&
            bytes[2] == 0xDF.toByte() && bytes[3] == 0xA3.toByte()
        ) return true
        // Ogg: OggS
        if (bytes[0] == 'O'.code.toByte() && bytes[1] == 'g'.code.toByte() &&
            bytes[2] == 'g'.code.toByte() && bytes[3] == 'S'.code.toByte()
        ) return true
        // WebVTT
        val textStart = bytes.decodeToString(0, minOf(bytes.size, 16))
        if (textStart.startsWith("WEBVTT")) return true
        return false
    }
}
