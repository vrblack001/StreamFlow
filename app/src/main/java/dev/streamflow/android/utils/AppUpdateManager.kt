package dev.streamflow.android.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.streamflow.android.BuildConfig
import dev.streamflow.android.data.api.GitHubAssetDto
import dev.streamflow.android.data.api.GitHubReleaseService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class AvailableUpdate(
    val versionName: String,
    val title: String,
    val changelog: String,
    val apkUrl: String,
    val expectedSizeBytes: Long
)

enum class UpdateStatus {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    AVAILABLE,
    DOWNLOADING,
    READY_TO_INSTALL,
    NEEDS_PERMISSION,
    ERROR
}

data class AppUpdateUiState(
    val status: UpdateStatus = UpdateStatus.IDLE,
    val availableUpdate: AvailableUpdate? = null,
    val downloadProgress: Int = 0,
    val downloadedApkPath: String? = null,
    val errorResId: Int? = null
)

/**
 * Secure in-app self-updater backed by GitHub Releases.
 * Enforces HTTPS host allowlisting, SemVer comparison, ABI matching,
 * canonical path safety, size verification, and APK/ZIP magic-byte validation.
 */
@Singleton
class AppUpdateManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val releaseService: GitHubReleaseService,
    private val baseClient: OkHttpClient,
    private val prefs: PreferencesManager
) {
    private val _state = MutableStateFlow(AppUpdateUiState())
    val state: StateFlow<AppUpdateUiState> = _state.asStateFlow()

    @Volatile
    private var hasAutoCheckedThisSession = false

    suspend fun autoCheckIfEnabled() {
        if (hasAutoCheckedThisSession) return
        hasAutoCheckedThisSession = true
        if (prefs.autoCheckUpdates.first()) {
            checkForUpdate(silentIfUpToDate = true)
        }
    }

    suspend fun checkForUpdate(silentIfUpToDate: Boolean = false) {
        if (_state.value.status == UpdateStatus.DOWNLOADING) return
        _state.update { it.copy(status = UpdateStatus.CHECKING, errorResId = null) }

        withContext(Dispatchers.IO) {
            runCatching { releaseService.getLatestRelease() }
                .onSuccess { release ->
                    if (release.draft || release.prerelease) {
                        _state.update {
                            it.copy(status = if (silentIfUpToDate) UpdateStatus.IDLE else UpdateStatus.UP_TO_DATE)
                        }
                        return@onSuccess
                    }

                    val remoteVersion = normalizeSemVer(release.tagName)
                    val currentVersion = normalizeSemVer(BuildConfig.VERSION_NAME)

                    if (compareSemVer(remoteVersion, currentVersion) > 0) {
                        val asset = selectBestApkAsset(release.assets)
                        if (asset != null && isTrustedGitHubDownloadUrl(asset.downloadUrl)) {
                            _state.update {
                                it.copy(
                                    status = UpdateStatus.AVAILABLE,
                                    availableUpdate = AvailableUpdate(
                                        versionName = remoteVersion,
                                        title = release.name.ifBlank { "v$remoteVersion" },
                                        changelog = release.body.take(1500),
                                        apkUrl = asset.downloadUrl,
                                        expectedSizeBytes = asset.size
                                    ),
                                    downloadProgress = 0
                                )
                            }
                        } else {
                            _state.update {
                                it.copy(status = if (silentIfUpToDate) UpdateStatus.IDLE else UpdateStatus.UP_TO_DATE)
                            }
                        }
                    } else {
                        _state.update {
                            it.copy(status = if (silentIfUpToDate) UpdateStatus.IDLE else UpdateStatus.UP_TO_DATE)
                        }
                    }
                }
                .onFailure {
                    _state.update {
                        it.copy(
                            status = if (silentIfUpToDate) UpdateStatus.IDLE else UpdateStatus.ERROR,
                            errorResId = if (silentIfUpToDate) null else dev.streamflow.android.R.string.update_check_failed
                        )
                    }
                }
        }
    }

    suspend fun downloadAndInstall() {
        val update = _state.value.availableUpdate ?: return
        if (!isTrustedGitHubDownloadUrl(update.apkUrl)) {
            _state.update {
                it.copy(status = UpdateStatus.ERROR, errorResId = dev.streamflow.android.R.string.error_unsafe_https_url)
            }
            return
        }

        val existingPath = _state.value.downloadedApkPath
        if (!existingPath.isNullOrBlank()) {
            val existingFile = File(existingPath)
            if (existingFile.exists() && isValidApkFile(existingFile, update.expectedSizeBytes)) {
                launchInstaller(existingFile)
                return
            }
        }

        _state.update { it.copy(status = UpdateStatus.DOWNLOADING, downloadProgress = 0, errorResId = null) }

        withContext(Dispatchers.IO) {
            val updatesDir = File(context.cacheDir, "app_updates").apply { mkdirs() }
            val safeName = UrlSecurityValidator.sanitizeFileName("muslimtube_${update.versionName}", "apk")
            val targetFile = UrlSecurityValidator.resolveSafeChildFile(updatesDir, safeName)
            val tempFile = UrlSecurityValidator.resolveSafeChildFile(updatesDir, "$safeName.part")

            runCatching {
                val downloadClient = baseClient.newBuilder()
                    .readTimeout(60, TimeUnit.SECONDS)
                    .callTimeout(240, TimeUnit.SECONDS)
                    .build()

                val request = Request.Builder().url(update.apkUrl).build()
                downloadClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("HTTP ${response.code}")
                    }
                    // Verify final host after safe redirects
                    if (!isTrustedGitHubDownloadUrl(response.request.url.toString())) {
                        throw SecurityException("Untrusted redirect target")
                    }

                    val body = response.body ?: throw IllegalStateException("Empty body")
                    val totalBytes = body.contentLength().takeIf { it > 0 } ?: update.expectedSizeBytes

                    body.byteStream().use { input ->
                        FileOutputStream(tempFile).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var downloaded = 0L
                            var lastPercent = -1
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloaded += read
                                if (totalBytes > 0) {
                                    val pct = ((downloaded * 100) / totalBytes).toInt().coerceIn(0, 100)
                                    if (pct != lastPercent) {
                                        lastPercent = pct
                                        _state.update { it.copy(downloadProgress = pct) }
                                    }
                                }
                            }
                            output.flush()
                        }
                    }
                }

                if (!isValidApkFile(tempFile, update.expectedSizeBytes)) {
                    tempFile.delete()
                    throw SecurityException("Invalid APK signature or size")
                }

                if (targetFile.exists()) targetFile.delete()
                check(tempFile.renameTo(targetFile)) { "Failed to finalize APK file" }
                targetFile
            }.onSuccess { apkFile ->
                _state.update {
                    it.copy(
                        status = UpdateStatus.READY_TO_INSTALL,
                        downloadProgress = 100,
                        downloadedApkPath = apkFile.absolutePath
                    )
                }
                withContext(Dispatchers.Main) {
                    launchInstaller(apkFile)
                }
            }.onFailure {
                tempFile.delete()
                _state.update {
                    it.copy(
                        status = UpdateStatus.ERROR,
                        errorResId = dev.streamflow.android.R.string.update_download_failed
                    )
                }
            }
        }
    }

    fun dismissPrompt() {
        _state.update { it.copy(status = UpdateStatus.IDLE, errorResId = null) }
    }

    fun retryInstallIfDownloaded() {
        val path = _state.value.downloadedApkPath ?: return
        val file = File(path)
        if (file.exists()) {
            launchInstaller(file)
        }
    }

    private fun launchInstaller(apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            _state.update { it.copy(status = UpdateStatus.NEEDS_PERMISSION) }
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(permIntent)
            return
        }

        val uri = FileProvider.getUriForFile(
            context,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
    }

    private fun selectBestApkAsset(assets: List<GitHubAssetDto>): GitHubAssetDto? {
        val apkAssets = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apkAssets.isEmpty()) return null

        for (abi in Build.SUPPORTED_ABIS) {
            val match = apkAssets.firstOrNull { it.name.contains(abi, ignoreCase = true) }
            if (match != null) return match
        }
        return apkAssets.firstOrNull { it.name.contains("universal", ignoreCase = true) }
            ?: apkAssets.firstOrNull()
    }

    private fun isTrustedGitHubDownloadUrl(rawUrl: String): Boolean {
        val parsed = rawUrl.toHttpUrlOrNull() ?: return false
        if (!UrlSecurityValidator.isSafeHttpUrlSyntax(parsed)) return false
        val host = parsed.host.lowercase()
        return host == "github.com" ||
            host.endsWith(".github.com") ||
            host == "githubusercontent.com" ||
            host.endsWith(".githubusercontent.com")
    }

    private fun isValidApkFile(file: File, expectedSize: Long): Boolean {
        if (!file.exists() || file.length() < 1_000_000L) return false
        if (expectedSize > 0 && file.length() != expectedSize) return false
        val header = ByteArray(4)
        file.inputStream().use { input ->
            if (input.read(header) < 4) return false
        }
        // Standard ZIP / APK header: PK\x03\x04
        return header[0] == 0x50.toByte() &&
            header[1] == 0x4B.toByte() &&
            header[2] == 0x03.toByte() &&
            header[3] == 0x04.toByte()
    }

    private fun normalizeSemVer(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").substringBefore("-")

    private fun compareSemVer(a: String, b: String): Int {
        val partsA = a.split(".").map { it.toIntOrNull() ?: 0 }
        val partsB = b.split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val va = partsA.getOrElse(i) { 0 }
            val vb = partsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
