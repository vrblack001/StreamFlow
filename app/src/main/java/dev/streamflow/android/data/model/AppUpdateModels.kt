package dev.streamflow.android.data.model

import com.google.gson.annotations.SerializedName
import java.io.File

data class GitHubReleaseDto(
    @SerializedName("tag_name") val tagName: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("body") val body: String = "",
    @SerializedName("prerelease") val prerelease: Boolean = false,
    @SerializedName("draft") val draft: Boolean = false,
    @SerializedName("assets") val assets: List<GitHubAssetDto> = emptyList()
)

data class GitHubAssetDto(
    @SerializedName("name") val name: String = "",
    @SerializedName("size") val size: Long = 0L,
    @SerializedName("browser_download_url") val browserDownloadUrl: String = ""
)

data class AppUpdateInfo(
    val versionName: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val downloadUrl: String,
    val assetName: String,
    val fileSizeBytes: Long
)

sealed class AppUpdateState {
    data object Idle : AppUpdateState()
    data object Checking : AppUpdateState()
    data object UpToDate : AppUpdateState()
    data class Available(val info: AppUpdateInfo) : AppUpdateState()
    data class Downloading(val progressPercent: Int, val info: AppUpdateInfo) : AppUpdateState()
    data class NeedsInstallPermission(val apkFile: File, val info: AppUpdateInfo) : AppUpdateState()
    data class ReadyToInstall(val apkFile: File, val info: AppUpdateInfo) : AppUpdateState()
    data class Error(val message: String) : AppUpdateState()
}
