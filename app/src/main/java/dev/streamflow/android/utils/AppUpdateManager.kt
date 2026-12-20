package dev.streamflow.android.utils

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.streamflow.android.BuildConfig
import dev.streamflow.android.R
import dev.streamflow.android.data.api.GitHubReleaseService
import dev.streamflow.android.data.model.AppUpdateInfo
import dev.streamflow.android.data.model.AppUpdateState
import dev.streamflow.android.data.model.GitHubAssetDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Hardened in-app updater powered by GitHub Releases.
 * - Checks only https://api.github.com/repos/vrblack001/StreamFlow/releases/latest
 * - Enforces trusted GitHub/GitHubUserContent HTTPS download domains
 * - Verifies ZIP/APK magic bytes, packageName match, no downgrade, and signing match
 * - Cleans stale updates and installs via scoped FileProvider
 */
@Singleton
class AppUpdateManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val releaseService: GitHubReleaseService,
    baseOkHttpClient: OkHttpClient
) {
    private val downloadClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.MINUTES)
        .build()

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    @Volatile
    private var hasAutoCheckedThisSession = false

    suspend fun checkForUpdatesIfNeeded(autoCheckEnabled: Boolean) {
        if (!autoCheckEnabled || hasAutoCheckedThisSession) return
        hasAutoCheckedThisSession = true
        checkForUpdates(silent = true)
    }

    suspend fun checkForUpdates(silent: Boolean = false) {
        if (!silent) _state.value = AppUpdateState.Checking

        withContext(Dispatchers.IO) {
            runCatching {
                val release = releaseService.getLatestRelease()
                if (release.draft || release.prerelease) {
                    if (!silent) _state.value = AppUpdateState.UpToDate
                    return@runCatching
                }

                val latestVer = normalizeVersion(release.tagName)
                val currentVer = normalizeVersion(BuildConfig.VERSION_NAME)

                if (!isNewerVersion(latestVer, currentVer)) {
                    if (!silent) _state.value = AppUpdateState.UpToDate
                    return@runCatching
                }

                val asset = selectBestApkAsset(release.assets)
                    ?: throw IllegalStateException("NO_MATCHING_APK_ASSET")

                if (!isTrustedDownloadUrl(asset.browserDownloadUrl)) {
                    throw SecurityException("UNTRUSTED_UPDATE_URL")
                }

                val info = AppUpdateInfo(
                    versionName = latestVer,
                    releaseTitle = release.name.ifBlank { "v$latestVer" },
                    releaseNotes = release.body.take(1200),
                    downloadUrl = asset.browserDownloadUrl,
                    assetName = asset.name,
                    fileSizeBytes = asset.size
                )
                _state.value = AppUpdateState.Available(info)
            }.onFailure {
                if (!silent) {
                    _state.value = AppUpdateState.Error(context.getString(R.string.update_check_failed))
                }
            }
        }
    }

    suspend fun downloadAndInstall(info: AppUpdateInfo) {
        if (!isTrustedDownloadUrl(info.downloadUrl)) {
            _state.value = AppUpdateState.Error(context.getString(R.string.update_verification_failed))
            return
        }

        _state.value = AppUpdateState.Downloading(0, info)

        withContext(Dispatchers.IO) {
            runCatching {
                val updatesDir = File(context.cacheDir, UPDATES_DIR).apply { mkdirs() }
                // Clean old cached APKs before downloading
                updatesDir.listFiles()?.forEach { it.delete() }

                val safeName = UrlSecurityValidator.sanitizeFileName(
                    "StreamFlow-${info.versionName}",
                    "apk"
                )
                val targetFile = UrlSecurityValidator.resolveSafeChildFile(updatesDir, safeName)

                val request = Request.Builder().url(info.downloadUrl).build()
                downloadClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("HTTP ${response.code}")
                    }
                    val body = response.body ?: throw IllegalStateException("Empty body")
                    val totalBytes = body.contentLength().takeIf { it > 0 } ?: info.fileSizeBytes

                    FileOutputStream(targetFile).use { out ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(16 * 1024)
                            var downloaded = 0L
                            var lastPercent = -1
                            while (true) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                out.write(buffer, 0, read)
                                downloaded += read
                                if (totalBytes > 0) {
                                    val percent = ((downloaded * 100) / totalBytes).toInt().coerceIn(0, 100)
                                    if (percent != lastPercent) {
                                        lastPercent = percent
                                        _state.value = AppUpdateState.Downloading(percent, info)
                                    }
                                }
                            }
                            out.flush()
                        }
                    }
                }

                if (!verifyDownloadedApk(targetFile, info.fileSizeBytes)) {
                    targetFile.delete()
                    throw SecurityException("APK_VERIFICATION_FAILED")
                }

                if (!context.packageManager.canRequestPackageInstalls()) {
                    _state.value = AppUpdateState.NeedsInstallPermission(targetFile, info)
                } else {
                    _state.value = AppUpdateState.ReadyToInstall(targetFile, info)
                    launchInstaller(targetFile)
                }
            }.onFailure { err ->
                val msg = if (err is SecurityException) {
                    context.getString(R.string.update_verification_failed)
                } else {
                    context.getString(R.string.update_download_failed)
                }
                _state.value = AppUpdateState.Error(msg)
            }
        }
    }

    fun retryInstallIfPermitted() {
        val current = _state.value
        val file = when (current) {
            is AppUpdateState.NeedsInstallPermission -> current.apkFile
            is AppUpdateState.ReadyToInstall -> current.apkFile
            else -> return
        }
        val info = when (current) {
            is AppUpdateState.NeedsInstallPermission -> current.info
            is AppUpdateState.ReadyToInstall -> current.info
            else -> return
        }
        if (!file.exists()) {
            _state.value = AppUpdateState.Available(info)
            return
        }
        if (context.packageManager.canRequestPackageInstalls()) {
            _state.value = AppUpdateState.ReadyToInstall(file, info)
            launchInstaller(file)
        } else {
            openUnknownSourcesSettings()
        }
    }

    fun openUnknownSourcesSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun dismiss() {
        _state.value = AppUpdateState.Idle
    }

    private fun launchInstaller(apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun verifyDownloadedApk(file: File, expectedSize: Long): Boolean {
        if (!file.exists() || file.length() < 1024) return false
        if (expectedSize > 0 && file.length() != expectedSize) return false

        // 1. Verify ZIP/APK magic bytes ("PK\x03\x04")
        val header = ByteArray(4)
        file.inputStream().use { if (it.read(header) < 4) return false }
        if (header[0] != 0x50.toByte() || header[1] != 0x4B.toByte() ||
            header[2] != 0x03.toByte() || header[3] != 0x04.toByte()
        ) return false

        // 2. Verify packageName, anti-downgrade versionCode, and matching signer if available
        val pm = context.packageManager
        val archiveInfo = getPackageArchiveInfoCompat(pm, file.absolutePath) ?: return false
        if (archiveInfo.packageName != context.packageName) return false

        val currentInfo = getCurrentPackageInfoCompat(pm) ?: return false
        if (archiveInfo.longVersionCode < currentInfo.longVersionCode) return false

        val currentSigners = currentInfo.signingInfo?.apkContentsSigners
        val archiveSigners = archiveInfo.signingInfo?.apkContentsSigners
        if (currentSigners != null && archiveSigners != null) {
            val matches = archiveSigners.any { a -> currentSigners.any { c -> c == a } }
            if (!matches) return false
        }
        return true
    }

    @Suppress("DEPRECATION")
    private fun getPackageArchiveInfoCompat(pm: PackageManager, path: String): PackageInfo? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(
                path,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
            )
        } else {
            pm.getPackageArchiveInfo(path, PackageManager.GET_SIGNING_CERTIFICATES)
        }
    }

    @Suppress("DEPRECATION")
    private fun getCurrentPackageInfoCompat(pm: PackageManager): PackageInfo? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(
                context.packageName,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())
            )
        } else {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        }
    }

    private fun selectBestApkAsset(assets: List<GitHubAssetDto>): GitHubAssetDto? {
        val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
        if (apks.isEmpty()) return null
        for (abi in Build.SUPPORTED_ABIS) {
            val match = apks.firstOrNull { it.name.contains(abi, ignoreCase = true) }
            if (match != null) return match
        }
        return apks.firstOrNull { it.name.contains("universal", ignoreCase = true) } ?: apks.first()
    }

    private fun isTrustedDownloadUrl(rawUrl: String): Boolean {
        val parsed = rawUrl.toHttpUrlOrNull() ?: return false
        if (!UrlSecurityValidator.isSafeHttpUrlSyntax(parsed)) return false
        val host = parsed.host.lowercase()
        return host == "github.com" || host.endsWith(".github.com") || host.endsWith(".githubusercontent.com")
    }

    private fun normalizeVersion(raw: String): String =
        raw.trim().removePrefix("v").removePrefix("V").substringBefore("-")

    private fun isNewerVersion(candidate: String, current: String): Boolean {
        val cParts = candidate.split(".").map { it.toIntOrNull() ?: 0 }
        val curParts = current.split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(cParts.size, curParts.size)
        for (i in 0 until maxLen) {
            val a = cParts.getOrElse(i) { 0 }
            val b = curParts.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    companion object {
        private const val UPDATES_DIR = "updates"
    }
}
