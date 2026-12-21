package dev.streamflow.android.utils

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import kotlinx.coroutines.flow.first
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

data class RemoteModerationList(
    val keywords: Set<String> = emptySet(),
    val channelIds: Set<String> = emptySet(),
    val videoIds: Set<String> = emptySet()
) {
    val entryCount: Int get() = keywords.size + channelIds.size + videoIds.size

    fun matches(text: String, channelId: String? = null, videoId: String? = null): Boolean {
        if (channelId != null && channelId in channelIds) return true
        if (videoId != null && videoId in videoIds) return true
        val normalized = ContentModeration.normalize(text)
        return keywords.any(normalized::contains)
    }
}

data class RemoteModerationListInfo(
    val enabled: Boolean = false,
    val entryCount: Int = 0,
    val updatedAtMillis: Long? = null,
    val hasError: Boolean = false
)

data class RemoteModerationListsStatus(
    val isRefreshing: Boolean = false,
    val women: RemoteModerationListInfo = RemoteModerationListInfo(),
    val music: RemoteModerationListInfo = RemoteModerationListInfo()
)

data class RemoteModerationLists(
    val women: RemoteModerationList = RemoteModerationList(),
    val music: RemoteModerationList = RemoteModerationList()
)

@Singleton
class RemoteModerationListManager @Inject constructor(
    @ApplicationContext context: Context,
    private val client: OkHttpClient,
    private val prefs: PreferencesManager
) {
    private val listDirectory = File(context.filesDir, "moderation_lists")
    private val refreshMutex = Mutex()
    private val refreshScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, error ->
            Log.e("RemoteModerationLists", "Unable to refresh configured lists", error)
            _status.value = _status.value.copy(
                isRefreshing = false,
                women = _status.value.women.copy(hasError = true),
                music = _status.value.music.copy(hasError = true)
            )
        }
    )
    private val _status = MutableStateFlow(RemoteModerationListsStatus())
    val status: StateFlow<RemoteModerationListsStatus> = _status.asStateFlow()

    fun enqueueRefresh(force: Boolean = false) {
        refreshScope.launch { refreshConfiguredLists(force) }
    }

    suspend fun refreshConfiguredLists(force: Boolean = false) = withContext(Dispatchers.IO) {
        refreshMutex.withLock {
            _status.updateRefreshing(true)
            try {
                val womenInfo = refreshCategory(
                    file = File(listDirectory, "women.list"),
                    url = prefs.remoteWomenListUrl.first(),
                    enabled = prefs.remoteWomenListEnabled.first(),
                    force = force
                )
                val musicInfo = refreshCategory(
                    file = File(listDirectory, "music.list"),
                    url = prefs.remoteMusicListUrl.first(),
                    enabled = prefs.remoteMusicListEnabled.first(),
                    force = force
                )
                _status.value = RemoteModerationListsStatus(women = womenInfo, music = musicInfo)
            } finally {
                if (_status.value.isRefreshing) {
                    _status.value = _status.value.copy(isRefreshing = false)
                }
            }
        }
    }

    suspend fun currentLists(): RemoteModerationLists = withContext(Dispatchers.IO) {
        val womenEnabled = prefs.remoteWomenListEnabled.first()
        val musicEnabled = prefs.remoteMusicListEnabled.first()
        RemoteModerationLists(
            women = if (womenEnabled) readCache(File(listDirectory, "women.list")).list else RemoteModerationList(),
            music = if (musicEnabled) readCache(File(listDirectory, "music.list")).list else RemoteModerationList()
        )
    }

    private suspend fun refreshCategory(
        file: File,
        url: String,
        enabled: Boolean,
        force: Boolean
    ): RemoteModerationListInfo {
        val cached = readCache(file)
        if (!enabled || url.isBlank()) {
            return cached.info(enabled = enabled)
        }

        val parsedUrl = url.toHttpUrlOrNull()
        if (parsedUrl == null || !UrlSecurityValidator.isSafeHttpUrlSyntax(parsedUrl) || parsedUrl.query != null) {
            return cached.info(enabled = true, hasError = true)
        }

        val sourceHash = sha256(url)
        val freshEnough = cached.sourceHash == sourceHash &&
            cached.updatedAt != null &&
            System.currentTimeMillis() - cached.updatedAt < REFRESH_INTERVAL_MS
        if (!force && freshEnough) {
            return cached.info(enabled = true)
        }

        return try {
            val sourceText = download(url)
            val list = parseList(sourceText)
            writeCache(file, sourceHash, list)
            readCache(file).info(enabled = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            cached.info(enabled = true, hasError = true)
        } catch (e: IllegalArgumentException) {
            cached.info(enabled = true, hasError = true)
        } catch (e: SecurityException) {
            cached.info(enabled = true, hasError = true)
        }
    }

    private fun download(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "text/plain")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Blocklist HTTP ${response.code}")
            if (!UrlSecurityValidator.isSafeHttpsSyntax(response.request.url.toString())) {
                throw SecurityException("Unsafe blocklist redirect")
            }
            val body = response.body ?: throw IOException("Empty blocklist response")
            if (body.contentLength() > MAX_LIST_BYTES) {
                throw IOException("Blocklist exceeds size limit")
            }
            val output = ByteArrayOutputStream()
            body.byteStream().use { input ->
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read == -1) break
                    total += read
                    if (total > MAX_LIST_BYTES) throw IOException("Blocklist exceeds size limit")
                    output.write(buffer, 0, read)
                }
            }
            return output.toByteArray().toString(StandardCharsets.UTF_8)
        }
    }

    private fun parseList(source: String): RemoteModerationList {
        val keywords = linkedSetOf<String>()
        val channelIds = linkedSetOf<String>()
        val videoIds = linkedSetOf<String>()
        var entryCount = 0

        for (rawLine in source.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            entryCount++
            if (entryCount > MAX_LIST_ENTRIES) throw IllegalArgumentException("Too many blocklist entries")

            when {
                line.startsWith("channel:", ignoreCase = true) -> {
                    val id = UrlSecurityValidator.sanitizeChannelId(line.substringAfter(':').trim())
                        ?: throw IllegalArgumentException("Invalid channel entry")
                    channelIds += id
                }
                line.startsWith("video:", ignoreCase = true) -> {
                    val id = UrlSecurityValidator.sanitizeVideoId(line.substringAfter(':').trim())
                        ?: throw IllegalArgumentException("Invalid video entry")
                    videoIds += id
                }
                line.startsWith("keyword:", ignoreCase = true) -> addKeyword(line.substringAfter(':').trim(), keywords)
                ':' !in line -> addKeyword(line, keywords)
                else -> throw IllegalArgumentException("Unknown blocklist entry type")
            }
        }

        if (entryCount == 0) throw IllegalArgumentException("Blocklist is empty")
        return RemoteModerationList(keywords, channelIds, videoIds)
    }

    private fun addKeyword(raw: String, keywords: MutableSet<String>) {
        val keyword = ContentModeration.normalize(raw)
        if (keyword.length !in MIN_KEYWORD_LENGTH..MAX_KEYWORD_LENGTH || keyword.any(Char::isISOControl)) {
            throw IllegalArgumentException("Invalid keyword entry")
        }
        keywords += keyword
    }

    private fun writeCache(file: File, sourceHash: String, list: RemoteModerationList) {
        if (!listDirectory.exists() && !listDirectory.mkdirs()) {
            throw IOException("Unable to create blocklist cache")
        }
        val updatedAt = System.currentTimeMillis()
        val tempFile = File(listDirectory, "${file.name}.part")
        tempFile.bufferedWriter(StandardCharsets.UTF_8).use { writer ->
            writer.appendLine("# streamflow-list-v1")
            writer.appendLine("# source-sha256:$sourceHash")
            writer.appendLine("# updated-at:$updatedAt")
            list.keywords.forEach { writer.appendLine("keyword:$it") }
            list.channelIds.forEach { writer.appendLine("channel:$it") }
            list.videoIds.forEach { writer.appendLine("video:$it") }
        }
        if (!tempFile.renameTo(file)) {
            tempFile.delete()
            throw IOException("Unable to save blocklist cache")
        }
    }

    private fun readCache(file: File): CachedList {
        if (!file.isFile) return CachedList()
        if (file.length() > MAX_LIST_BYTES) return CachedList(hasError = true)
        return try {
            val lines = file.readLines(StandardCharsets.UTF_8)
            val sourceHash = lines.firstOrNull { it.startsWith("# source-sha256:") }
                ?.substringAfter(':')
                ?.trim()
            val updatedAt = lines.firstOrNull { it.startsWith("# updated-at:") }
                ?.substringAfter(':')
                ?.toLongOrNull()
            val cachedContent = lines.asSequence()
                .filterNot { it.isBlank() || it.startsWith("#") }
                .joinToString("\n")
            CachedList(parseList(cachedContent), sourceHash, updatedAt)
        } catch (_: IOException) {
            CachedList(hasError = true)
        } catch (_: IllegalArgumentException) {
            CachedList(hasError = true)
        } catch (_: SecurityException) {
            CachedList(hasError = true)
        }
    }

    private fun CachedList.info(enabled: Boolean, hasError: Boolean = false) =
        RemoteModerationListInfo(
            enabled = enabled,
            entryCount = list.entryCount,
            updatedAtMillis = updatedAt,
            hasError = hasError || this.hasError
        )

    private fun sha256(value: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun MutableStateFlow<RemoteModerationListsStatus>.updateRefreshing(refreshing: Boolean) {
        value = value.copy(isRefreshing = refreshing)
    }

    private data class CachedList(
        val list: RemoteModerationList = RemoteModerationList(),
        val sourceHash: String? = null,
        val updatedAt: Long? = null,
        val hasError: Boolean = false
    )

    companion object {
        private const val REFRESH_INTERVAL_MS = 24L * 60 * 60 * 1000
        private const val MAX_LIST_BYTES = 2L * 1024 * 1024
        private const val MAX_LIST_ENTRIES = 50_000
        private const val MIN_KEYWORD_LENGTH = 2
        private const val MAX_KEYWORD_LENGTH = 120
    }
}
