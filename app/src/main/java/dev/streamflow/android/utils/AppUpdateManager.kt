package dev.streamflow.android.utils

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.streamflow.android.BuildConfig
import dev.streamflow.android.R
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
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class AvailableUpdate(
    val versionName: String,
    val title: String,
    val changelog: String,
    val apkUrl: String,
    val expectedSizeBytes: Long,
    val releasePageUrl: String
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
 * In-app updater backed by GitHub Releases.
 *
 * Security measures:
 *  - HTTPS-only URLs with strict GitHub host allow-listing
 *  - SafeDns + SafeRedirectInterceptor from the shared OkHttpClient
 *  - SemVer comparison, ABI matching, canonical cache path, size + ZIP magic checks
 *  - Genuine signer verification: the downloaded APK must have the SAME package
 *    name and signing certificate as the installed app. If the release was
 *    signed with a different key (e.g. CI-generated debug keystore), automatic
 *    installation is refused and the user is sent to the GitHub release page
 *    to install manually instead.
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
                    cleanupUpdateCache()
                    _state.update { it.copy(downloadedApkPath = null, downloadProgress = 0) }
                    if (release.draft || release.prerelease) {
                        _state.update {
                            it.copy(status = if (silentIfUpToDate) UpdateStatus.IDLE else UpdateStatus.UP_TO_DATE)
                        }
                        return@onSuccess
                    }

                    val remoteVersion = UpdateVersion.normalize(release.tagName)
                    val currentVersion = UpdateVersion.normalize(BuildConfig.VERSION_NAME)

                    if (UpdateVersion.compare(remoteVersion, currentVersion) > 0) {
                        val asset = selectBestApkAsset(release.assets)
                        if (asset != null && isTrustedGitHubDownloadUrl(asset.downloadUrl)) {
                            val releasePage = release.htmlUrl.takeIf {
                                isTrustedGitHubReleaseUrl(it)
                            } ?: RELEASES_PAGE_URL
                            _state.update {
                                it.copy(
                                    status = UpdateStatus.AVAILABLE,
                                    availableUpdate = AvailableUpdate(
                                        versionName = remoteVersion,
                                        title = release.name.ifBlank { "v$remoteVersion" },
                                        changelog = release.body.take(1500),
                                        apkUrl = asset.downloadUrl,
                                        expectedSizeBytes = asset.size,
                                        releasePageUrl = releasePage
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
                            errorResId = if (silentIfUpToDate) null else R.string.update_check_failed
                        )
                    }
                }
        }
    }

    suspend fun downloadAndInstall() {
        val update = _state.value.availableUpdate ?: return
        if (!isTrustedGitHubDownloadUrl(update.apkUrl)) {
            _state.update {
                it.copy(status = UpdateStatus.ERROR, errorResId = R.string.error_unsafe_https_url)
            }
            return
        }

        val existingPath = _state.value.downloadedApkPath
        if (!existingPath.isNullOrBlank()) {
            val existingFile = File(existingPath)
            if (existingFile.exists() && isValidApkArchive(existingFile, update.expectedSizeBytes)) {
                if (matchesInstalledPackage(existingFile)) {
                    launchInstaller(existingFile)
                } else {
                    fallbackToManualInstall(update)
                }
                return
            }
        }

        _state.update { it.copy(status = UpdateStatus.DOWNLOADING, downloadProgress = 0, errorResId = null) }

        withContext(Dispatchers.IO) {
            val updatesDir = File(context.cacheDir, "app_updates").apply { mkdirs() }
            val safeName = UrlSecurityValidator.sanitizeFileName("streamflow_${update.versionName}", "apk")
            val targetFile = UrlSecurityValidator.resolveSafeChildFile(updatesDir, safeName)
            val tempFile = UrlSecurityValidator.resolveSafeChildFile(updatesDir, "$safeName.part")

            runCatching {
                val downloadClient = baseClient.newBuilder()
                    .callTimeout(0, TimeUnit.MILLISECONDS)
                    .readTimeout(60, TimeUnit.SECONDS)
                    .build()

                val request = Request.Builder().url(update.apkUrl).build()
                downloadClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("HTTP ${response.code}")
                    }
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
                                if (downloaded > MAX_APK_BYTES) {
                                    throw SecurityException("Update file too large")
                                }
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

                if (!isValidApkArchive(tempFile, update.expectedSizeBytes)) {
                    tempFile.delete()
                    throw SecurityException("Invalid APK archive or size")
                }

                if (!matchesInstalledPackage(tempFile)) {
                    tempFile.delete()
                    return@runCatching ManualInstallRequired
                }

                if (targetFile.exists()) targetFile.delete()
                check(tempFile.renameTo(targetFile)) { "Failed to finalize APK file" }
                targetFile
            }.onSuccess { result ->
                if (result is ManualInstallRequired) {
                    tempFile.delete()
                    _state.update {
                        it.copy(
                            status = UpdateStatus.ERROR,
                            errorResId = R.string.update_manual_install_required
                        )
                    }
                    withContext(Dispatchers.Main) { openBrowser(update.releasePageUrl) }
                } else if (result is File) {
                    _state.update {
                        it.copy(
                            status = UpdateStatus.READY_TO_INSTALL,
                            downloadProgress = 100,
                            downloadedApkPath = result.absolutePath
                        )
                    }
                    withContext(Dispatchers.Main) { launchInstaller(result) }
                }
            }.onFailure {
                tempFile.delete()
                _state.update {
                    it.copy(
                        status = UpdateStatus.ERROR,
                        errorResId = R.string.update_download_failed
                    )
                }
            }
        }
    }

    fun dismissPrompt() {
        _state.update { it.copy(status = UpdateStatus.IDLE, errorResId = null) }
    }

    fun retryInstallIfDownloaded() {
        val update = _state.value.availableUpdate
        val path = _state.value.downloadedApkPath ?: return
        val file = File(path)
        if (!file.exists()) return
        if (update != null && !matchesInstalledPackage(file)) {
            fallbackToManualInstall(update)
            return
        }
        launchInstaller(file)
    }

    private fun fallbackToManualInstall(update: AvailableUpdate) {
        _state.update {
            it.copy(status = UpdateStatus.ERROR, errorResId = R.string.update_manual_install_required)
        }
        openBrowser(update.releasePageUrl)
    }

    private fun openBrowser(url: String) {
        if (!UrlSecurityValidator.isSafeHttpsSyntax(url)) return
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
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
            runCatching { context.startActivity(permIntent) }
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
        runCatching { context.startActivity(installIntent) }.onFailure {
            _state.update { s -> s.copy(status = UpdateStatus.ERROR, errorResId = R.string.update_download_failed) }
        }
    }

    private fun selectBestApkAsset(assets: List<GitHubAssetDto>): GitHubAssetDto? {
        val apkAssets = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apkAssets.isEmpty()) return null

        // Prefer ABI-specific APK if a release contains them.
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

    private fun isTrustedGitHubReleaseUrl(rawUrl: String): Boolean {
        val parsed = rawUrl.toHttpUrlOrNull() ?: return false
        return UrlSecurityValidator.isSafeHttpUrlSyntax(parsed) &&
            parsed.host.lowercase() == "github.com" &&
            parsed.encodedPath.startsWith("/vrblack001/StreamFlow/")
    }

    private fun cleanupUpdateCache() {
        val updatesDir = File(context.cacheDir, "app_updates")
        if (!updatesDir.exists()) return
        updatesDir.listFiles()?.forEach { file ->
            if (file.extension == "part" || file.extension == "apk") {
                file.delete()
            }
        }
    }

    private fun isValidApkArchive(file: File, expectedSize: Long): Boolean {
        if (!file.exists() || file.length() < 1_000_000L || file.length() > MAX_APK_BYTES) return false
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

    /**
     * True only when the archive's package name and signing certificate match
     * the currently installed app — a real anti-tampering / anti-signature-mismatch check.
     */
    private fun matchesInstalledPackage(apkFile: File): Boolean {
        return try {
            val pm = context.packageManager
            @Suppress("DEPRECATION")
            val ownInfo = pm.getPackageInfo(
                context.packageName,
                PackageManager.GET_SIGNING_CERTIFICATES
            )
            @Suppress("DEPRECATION")
            val archiveInfo = pm.getPackageArchiveInfo(
                apkFile.absolutePath,
                PackageManager.GET_SIGNING_CERTIFICATES
            ) ?: return false
            if (archiveInfo.packageName != context.packageName) return false
            val ownDigests = signerDigests(ownInfo) ?: return false
            val archiveDigests = signerDigests(archiveInfo) ?: return false
            ownDigests.intersect(archiveDigests).isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun signerDigests(info: android.content.pm.PackageInfo): Set<String>? {
        val signers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo ?: return null
            if (signingInfo.hasMultipleSigners()) signingInfo.apkContentsSigners
            else signingInfo.signingCertificateHistory
        } else {
            info.signatures
        }
        val digests = signers?.map { signer ->
            MessageDigest.getInstance("SHA-256")
                .digest(signer.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }?.toSet().orEmpty()
        return digests.takeIf { it.isNotEmpty() }
    }

    private object ManualInstallRequired

    companion object {
        private const val MAX_APK_BYTES = 300L * 1024 * 1024
        private const val RELEASES_PAGE_URL = "https://github.com/vrblack001/StreamFlow/releases/latest"
    }
}
