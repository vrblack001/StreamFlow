package dev.streamflow.android.utils

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.streamflow.android.data.local.dao.DownloadDao
import dev.streamflow.android.data.local.entity.DownloadEntity
import dev.streamflow.android.utils.UrlSecurityValidator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

enum class DownloadStatus { DOWNLOADING, COMPLETED, FAILED }

data class DownloadProgress(
    val videoId: String,
    val status: DownloadStatus,
    val percent: Int = 0,
    val title: String = "",
    val error: String? = null
)

/**
 * Application-scoped media downloader. Downloads continue while the user keeps
 * navigating inside the app (not tied to a single ViewModel).
 *
 * Files are stored in app-private storage (`filesDir/downloads`) so no storage
 * permission is required and other apps cannot read them.
 */
@Singleton
class DownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val baseClient: OkHttpClient,
    private val downloadDao: DownloadDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _progress = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())
    val progress: StateFlow<Map<String, DownloadProgress>> = _progress.asStateFlow()

    private val client: OkHttpClient = baseClient.newBuilder()
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun enqueue(
        videoId: String,
        title: String,
        thumbnail: String,
        uploaderName: String,
        duration: Long,
        url: String,
        extension: String,
        quality: String
    ) {
        val safeId = UrlSecurityValidator.sanitizeVideoId(videoId) ?: return
        if (_progress.value[safeId]?.status == DownloadStatus.DOWNLOADING) return
        if (!UrlSecurityValidator.isSafeHttpsSyntax(url)) {
            _progress.update {
                it + (safeId to DownloadProgress(
                    videoId = safeId,
                    status = DownloadStatus.FAILED,
                    title = title,
                    error = "Unsafe or non-HTTPS download URL"
                ))
            }
            return
        }

        val safeExt = extension.lowercase().filter { it.isLetterOrDigit() }.ifBlank { "mp4" }
        _progress.update {
            it + (safeId to DownloadProgress(safeId, DownloadStatus.DOWNLOADING, 0, title))
        }

        scope.launch {
            val dir = File(context.filesDir, "downloads").apply { mkdirs() }
            val fileName = UrlSecurityValidator.sanitizeFileName(safeId, safeExt)
            val target = UrlSecurityValidator.resolveSafeChildFile(dir, fileName)
            val temp = UrlSecurityValidator.resolveSafeChildFile(dir, "$fileName.part")
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
                    val body = response.body ?: throw IllegalStateException("Empty body")
                    val total = body.contentLength()
                    val maxBytes = if (safeExt == "m4a" || safeExt == "mp3" || safeExt == "webm") {
                        256L * 1024 * 1024
                    } else {
                        2L * 1024 * 1024 * 1024
                    }
                    if (total > maxBytes) throw IllegalStateException("File too large")
                    body.byteStream().use { input ->
                        FileOutputStream(temp).use { output ->
                            val buffer = ByteArray(32 * 1024)
                            var downloaded = 0L
                            var lastPercent = -1
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                downloaded += read
                                if (downloaded > maxBytes) {
                                    throw IllegalStateException("File too large")
                                }
                                output.write(buffer, 0, read)
                                if (total > 0) {
                                    val pct = ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                                    if (pct != lastPercent) {
                                        lastPercent = pct
                                        _progress.update { map ->
                                            map + (safeId to map[safeId].orEmptyProgress(safeId, title)
                                                .copy(status = DownloadStatus.DOWNLOADING, percent = pct))
                                        }
                                    }
                                }
                            }
                            output.flush()
                        }
                    }
                }

                val header = ByteArray(16)
                val readHeader = temp.inputStream().use { it.read(header) }
                val maxBytes = 2L * 1024 * 1024 * 1024
                val validHeader = readHeader > 0 &&
                    UrlSecurityValidator.isValidMediaHeader(header.copyOf(readHeader))
                if (!validHeader || temp.length() < 10_000L || temp.length() > maxBytes) {
                    temp.delete()
                    throw IllegalStateException("Invalid or empty media file")
                }
                if (target.exists()) target.delete()
                if (!temp.renameTo(target)) throw IllegalStateException("Unable to save file")

                // Replace any previous entry for this video.
                downloadDao.delete(safeId)
                downloadDao.insert(
                    DownloadEntity(
                        videoId = safeId,
                        title = title,
                        thumbnail = thumbnail,
                        filePath = target.absolutePath,
                        quality = quality,
                        fileSize = target.length(),
                        status = "completed"
                    )
                )
                _progress.update {
                    it + (safeId to DownloadProgress(safeId, DownloadStatus.COMPLETED, 100, title))
                }
            } catch (t: Throwable) {
                runCatching { temp.delete() }
                _progress.update {
                    it + (safeId to DownloadProgress(
                        safeId,
                        DownloadStatus.FAILED,
                        title = title,
                        error = t.message ?: "Download failed"
                    ))
                }
            }
        }
    }

    private fun DownloadProgress?.orEmptyProgress(id: String, title: String): DownloadProgress =
        this ?: DownloadProgress(id, DownloadStatus.DOWNLOADING, 0, title)

    fun deleteDownload(videoId: String) {
        val safeId = UrlSecurityValidator.sanitizeVideoId(videoId) ?: return
        scope.launch {
            downloadDao.getByVideoId(safeId)?.let { entry ->
                val file = File(entry.filePath)
                val base = File(context.filesDir, "downloads").canonicalPath
                if (file.canonicalPath.startsWith(base + File.separator)) {
                    runCatching { file.delete() }
                }
            }
            downloadDao.delete(safeId)
            _progress.update { it - safeId }
        }
    }

    fun clearFinishedStatus(videoId: String) {
        _progress.update { it - videoId }
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Android 14; Mobile; rv:126.0) Gecko/126.0 Firefox/126.0"
    }
}
