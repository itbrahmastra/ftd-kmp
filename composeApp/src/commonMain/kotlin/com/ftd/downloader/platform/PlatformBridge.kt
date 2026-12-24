package com.ftd.downloader.platform

import com.ftd.downloader.domain.model.AudioBitrate
import com.ftd.downloader.domain.model.DownloadFormat
import com.ftd.downloader.domain.model.LocalMediaFile
import com.ftd.downloader.domain.model.LocalTargetFormat
import com.ftd.downloader.domain.model.PlaylistPreviewInfo
import com.ftd.downloader.domain.model.ProgressSnapshot

data class PickedTextFile(
    val fileName: String,
    val content: String
)

data class PickedDirectory(
    val displayPath: String,
    val uriOrPath: String
)

data class DownloadRequest(
    val urls: List<String>,
    val format: DownloadFormat,
    val bitrate: AudioBitrate,
    val outputDirUri: String,
    val downloadEntirePlaylist: Boolean,
    val createPlaylistSubfolder: Boolean,
    val playlistRange: String,
    val downloadOnlyOnWifi: Boolean = true
)

data class LocalConvertRequest(
    val files: List<LocalMediaFile>,
    val targetFormat: LocalTargetFormat,
    val bitrate: AudioBitrate,
    val outputDirUri: String
)

data class BatchExecutionResult(
    val succeeded: Int,
    val failed: Int,
    val cancelled: Boolean,
    val paused: Boolean = false,
    val lastError: String? = null
)

/**
 * Platform abstraction implemented natively on Android (androidMain)
 * and Apple iOS (iosMain) so 100% of Compose UI and domain logic stays shared.
 */
interface PlatformBridge {
    val platformLabel: String

    fun getDefaultDirectory(): PickedDirectory
    suspend fun readClipboardText(): String?
    suspend fun copyToClipboard(text: String): Boolean = false
    suspend fun pickTextFile(): PickedTextFile?
    suspend fun pickMediaFiles(): List<LocalMediaFile>
    suspend fun pickOutputDirectory(): PickedDirectory?
    fun openOutputDirectory(uriOrPath: String): Boolean

    fun isFfmpegAvailable(): Boolean
    fun isWifiConnected(): Boolean = true
    fun setWifiStateListener(listener: ((isWifi: Boolean) -> Unit)?) {}
    fun pauseActiveDownload() {}
    fun resumeActiveDownload() {}

    suspend fun inspectPlaylist(url: String): Result<PlaylistPreviewInfo>

    suspend fun executeUrlDownloads(
        request: DownloadRequest,
        onStatus: (String) -> Unit,
        onProgress: (ProgressSnapshot) -> Unit
    ): BatchExecutionResult

    suspend fun executeLocalConversions(
        request: LocalConvertRequest,
        onStatus: (String) -> Unit,
        onProgress: (Float) -> Unit
    ): BatchExecutionResult

    fun requestCancel()
}
