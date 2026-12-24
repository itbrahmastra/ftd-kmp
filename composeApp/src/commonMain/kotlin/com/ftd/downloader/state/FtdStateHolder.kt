package com.ftd.downloader.state

import com.ftd.downloader.domain.model.AppUiState
import com.ftd.downloader.domain.model.AudioBitrate
import com.ftd.downloader.domain.model.DownloadFormat
import com.ftd.downloader.domain.model.LocalTargetFormat
import com.ftd.downloader.domain.model.MainTab
import com.ftd.downloader.domain.model.ProgressSnapshot
import com.ftd.downloader.domain.util.UrlUtils
import com.ftd.downloader.platform.DownloadRequest
import com.ftd.downloader.platform.LocalConvertRequest
import com.ftd.downloader.platform.PlatformBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class FtdStateHolder(
    private val bridge: PlatformBridge,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
) {
    private val defaultDir = bridge.getDefaultDirectory()

    private val _uiState = MutableStateFlow(
        AppUiState(
            outputDirDisplay = defaultDir.displayPath,
            outputDirUri = defaultDir.uriOrPath,
            isWifiConnected = bridge.isWifiConnected()
        )
    )
    val uiState: StateFlow<AppUiState> = _uiState.asStateFlow()

    init {
        bridge.setWifiStateListener { isWifi ->
            val wasProcessing = _uiState.value.isProcessingUrl
            val wifiOnly = _uiState.value.downloadOnlyOnWifi
            val wasPaused = _uiState.value.isPaused

            _uiState.update { it.copy(isWifiConnected = isWifi) }

            if (wasProcessing && wifiOnly && !isWifi) {
                pauseDownload("Wi-Fi disconnected. Waiting for Wi-Fi...")
            } else if (wasPaused && wifiOnly && isWifi) {
                resumeDownload()
            }
        }
    }

    fun selectTab(tab: MainTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun onUrlInputChanged(newText: String) {
        val urls = UrlUtils.extractUrls(newText)
        val playlists = urls.filter { UrlUtils.isPlaylistUrl(it) }
        _uiState.update {
            it.copy(
                urlInputText = newText,
                detectedUrls = urls,
                playlistUrls = playlists
            )
        }
    }

    fun pasteFromClipboard() {
        scope.launch {
            val clip = bridge.readClipboardText()?.trim().orEmpty()
            if (clip.isNotEmpty()) {
                val current = _uiState.value.urlInputText.trim()
                val updated = if (current.isEmpty()) clip else "$current\n$clip"
                onUrlInputChanged(updated)
            }
        }
    }

    fun browseTxtFile() {
        scope.launch {
            val picked = bridge.pickTextFile() ?: return@launch
            val extracted = UrlUtils.extractUrls(picked.content)
            if (extracted.isEmpty()) {
                _uiState.update {
                    it.copy(
                        errorDialogMessage = "No valid URLs starting with http:// or https:// found in '${picked.fileName}'."
                    )
                }
                return@launch
            }
            val playlists = extracted.filter { UrlUtils.isPlaylistUrl(it) }
            val plSuffix = if (playlists.isNotEmpty()) " (${playlists.size} playlist(s))" else ""
            _uiState.update {
                it.copy(
                    urlInputText = extracted.joinToString("\n"),
                    loadedTxtFileName = picked.fileName,
                    detectedUrls = extracted,
                    playlistUrls = playlists,
                    urlStatusMessage = "Loaded ${extracted.size} URLs from '${picked.fileName}'$plSuffix"
                )
            }
        }
    }

    fun clearUrls() {
        _uiState.update {
            it.copy(
                urlInputText = "",
                loadedTxtFileName = null,
                detectedUrls = emptyList(),
                playlistUrls = emptyList(),
                urlStatusMessage = "Ready",
                urlProgress = ProgressSnapshot()
            )
        }
    }

    fun previewPlaylist() {
        val urls = _uiState.value.detectedUrls
        if (urls.isEmpty()) {
            _uiState.update {
                it.copy(errorDialogMessage = "Please enter or load at least one valid URL to preview.")
            }
            return
        }
        val first = urls.first()
        val target = if (UrlUtils.isPlaylistUrl(first)) {
            UrlUtils.resolveCleanPlaylistUrl(first)
        } else {
            first
        }

        _uiState.update {
            it.copy(
                previewLoading = true,
                urlStatusMessage = "Fetching info for ${target.take(42)}..."
            )
        }

        scope.launch {
            val result = bridge.inspectPlaylist(target)
            result.onSuccess { info ->
                val summaryMsg = if (info.isPlaylist) {
                    "Playlist: '${info.title}' (${info.totalItems} items)"
                } else {
                    "Single video: '${info.title}'"
                }
                _uiState.update {
                    it.copy(
                        previewLoading = false,
                        playlistPreview = info,
                        urlStatusMessage = summaryMsg
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        previewLoading = false,
                        urlStatusMessage = "Preview error: ${err.message?.take(60) ?: "Unknown"}",
                        errorDialogMessage = err.message ?: "Failed to inspect URL."
                    )
                }
            }
        }
    }

    fun dismissPlaylistPreview() {
        _uiState.update { it.copy(playlistPreview = null) }
    }

    fun dismissErrorDialog() {
        _uiState.update { it.copy(errorDialogMessage = null) }
    }

    fun selectDownloadFormat(format: DownloadFormat) {
        _uiState.update { it.copy(downloadFormat = format) }
    }

    fun selectUrlBitrate(bitrate: AudioBitrate) {
        _uiState.update { it.copy(urlBitrate = bitrate) }
    }

    fun setDownloadEntirePlaylist(enabled: Boolean) {
        _uiState.update { it.copy(downloadEntirePlaylist = enabled) }
    }

    fun setCreatePlaylistSubfolder(enabled: Boolean) {
        _uiState.update { it.copy(createPlaylistSubfolder = enabled) }
    }

    fun onPlaylistRangeChanged(range: String) {
        _uiState.update { it.copy(playlistRange = range) }
    }

    fun browseOutputDirectory() {
        scope.launch {
            val picked = bridge.pickOutputDirectory() ?: return@launch
            _uiState.update {
                it.copy(
                    outputDirDisplay = picked.displayPath,
                    outputDirUri = picked.uriOrPath
                )
            }
        }
    }

    fun openOutputDirectory() {
        val ok = bridge.openOutputDirectory(_uiState.value.outputDirUri)
        if (!ok) {
            _uiState.update {
                it.copy(errorDialogMessage = "Folder could not be opened: ${it.outputDirDisplay}")
            }
        }
    }

    fun setDownloadOnlyOnWifi(enabled: Boolean) {
        _uiState.update { it.copy(downloadOnlyOnWifi = enabled) }
        if (enabled && _uiState.value.isProcessingUrl && !bridge.isWifiConnected()) {
            pauseDownload("Wi-Fi disconnected. Waiting for Wi-Fi...")
        }
    }

    fun openProgressDetails() {
        _uiState.update { it.copy(showProgressDetails = true) }
    }

    fun dismissProgressDetails() {
        _uiState.update { it.copy(showProgressDetails = false) }
    }

    fun copyDetailedLogs() {
        val logs = _uiState.value.urlDetailedLogs
        if (logs.isNotEmpty()) {
            val text = logs.joinToString("\n")
            scope.launch {
                bridge.copyToClipboard(text)
            }
        }
    }

    fun pauseDownload(reason: String = "Download paused") {
        bridge.pauseActiveDownload()
        _uiState.update {
            it.copy(
                isPaused = true,
                pauseReason = reason,
                urlStatusMessage = "Paused: $reason"
            )
        }
    }

    fun resumeDownload() {
        if (!_uiState.value.isPaused && !_uiState.value.isProcessingUrl) {
            startUrlDownload()
            return
        }
        if (_uiState.value.downloadOnlyOnWifi && !bridge.isWifiConnected()) {
            _uiState.update {
                it.copy(
                    errorDialogMessage = "Cannot resume: Wi-Fi connection required when 'Download only on Wi-Fi' is active."
                )
            }
            return
        }

        bridge.resumeActiveDownload()
        _uiState.update {
            it.copy(
                isPaused = false,
                pauseReason = null,
                urlStatusMessage = "Resuming download..."
            )
        }
        startUrlDownload()
    }

    fun startUrlDownload() {
        val state = _uiState.value
        if (state.isProcessingUrl || state.isConvertingLocal) return
        if (state.detectedUrls.isEmpty()) {
            _uiState.update {
                it.copy(
                    urlStatusMessage = "Provide at least one valid URL or .txt file",
                    errorDialogMessage = "Please paste URL(s) or load a .txt file with valid http/https links."
                )
            }
            return
        }

        if (state.downloadOnlyOnWifi && !bridge.isWifiConnected()) {
            _uiState.update {
                it.copy(
                    isPaused = true,
                    pauseReason = "Wi-Fi disconnected. Waiting for Wi-Fi...",
                    urlStatusMessage = "Waiting for Wi-Fi connection...",
                    errorDialogMessage = "Cannot start download: 'Download only on Wi-Fi' is enabled and device is not on Wi-Fi."
                )
            }
            return
        }

        if ((state.downloadFormat == DownloadFormat.AUDIO_MP3 || state.downloadFormat == DownloadFormat.BOTH_MP4_MP3) &&
            !bridge.isFfmpegAvailable()
        ) {
            _uiState.update {
                it.copy(errorDialogMessage = "FFmpeg engine is not initialized. MP3 conversion requires FFmpeg.")
            }
            return
        }

        _uiState.update {
            it.copy(
                isProcessingUrl = true,
                isPaused = false,
                pauseReason = null,
                urlStatusMessage = "Starting queue for ${state.detectedUrls.size} item(s)...",
                urlProgress = ProgressSnapshot()
            )
        }

        scope.launch {
            val result = bridge.executeUrlDownloads(
                request = DownloadRequest(
                    urls = state.detectedUrls,
                    format = state.downloadFormat,
                    bitrate = state.urlBitrate,
                    outputDirUri = state.outputDirUri,
                    downloadEntirePlaylist = state.downloadEntirePlaylist,
                    createPlaylistSubfolder = state.createPlaylistSubfolder,
                    playlistRange = state.playlistRange.trim(),
                    downloadOnlyOnWifi = state.downloadOnlyOnWifi
                ),
                onStatus = { status ->
                    _uiState.update { it.copy(urlStatusMessage = status) }
                },
                onProgress = { snapshot ->
                    _uiState.update {
                        it.copy(
                            urlProgress = snapshot,
                            urlDetailedLogs = if (snapshot.recentLogs.isNotEmpty()) snapshot.recentLogs else it.urlDetailedLogs
                        )
                    }
                }
            )

            val finalMsg = when {
                result.paused -> "Paused: ${result.lastError ?: "Waiting for Wi-Fi"}. Tap Resume to continue."
                result.cancelled -> "Cancelled. Completed ${result.succeeded} item(s)."
                result.failed == 0 -> "Completed all ${result.succeeded} queue item(s)."
                else -> "Failed (${result.succeeded} ok, ${result.failed} failed): ${result.lastError ?: "Unknown error"}"
            }

            _uiState.update {
                it.copy(
                    isProcessingUrl = false,
                    isPaused = result.paused,
                    pauseReason = if (result.paused) result.lastError else null,
                    urlStatusMessage = finalMsg,
                    errorDialogMessage = if (!result.cancelled && !result.paused && result.failed > 0 && result.lastError != null) {
                        result.lastError
                    } else {
                        it.errorDialogMessage
                    },
                    urlProgress = if (!result.cancelled && !result.paused && result.failed == 0) {
                        it.urlProgress.copy(batchFraction = 1f)
                    } else {
                        it.urlProgress
                    }
                )
            }
        }
    }

    fun selectLocalMediaFiles() {
        scope.launch {
            val files = bridge.pickMediaFiles()
            if (files.isNotEmpty()) {
                _uiState.update {
                    it.copy(
                        selectedLocalFiles = files,
                        localStatusMessage = "Ready to convert ${files.size} file(s)",
                        localProgressFraction = 0f
                    )
                }
            }
        }
    }

    fun clearLocalMediaFiles() {
        _uiState.update {
            it.copy(
                selectedLocalFiles = emptyList(),
                localStatusMessage = "Ready",
                localProgressFraction = 0f
            )
        }
    }

    fun selectLocalTargetFormat(format: LocalTargetFormat) {
        _uiState.update { it.copy(localTargetFormat = format) }
    }

    fun selectLocalBitrate(bitrate: AudioBitrate) {
        _uiState.update { it.copy(localBitrate = bitrate) }
    }

    fun startLocalConversion() {
        val state = _uiState.value
        if (state.isConvertingLocal || state.isProcessingUrl) return
        if (state.selectedLocalFiles.isEmpty()) {
            _uiState.update {
                it.copy(errorDialogMessage = "Please select at least one media file to convert.")
            }
            return
        }
        if (!bridge.isFfmpegAvailable()) {
            _uiState.update {
                it.copy(errorDialogMessage = "FFmpeg is required for local media file conversion.")
            }
            return
        }

        _uiState.update {
            it.copy(
                isConvertingLocal = true,
                localStatusMessage = "Starting conversion of ${state.selectedLocalFiles.size} file(s)...",
                localProgressFraction = 0f
            )
        }

        scope.launch {
            val result = bridge.executeLocalConversions(
                request = LocalConvertRequest(
                    files = state.selectedLocalFiles,
                    targetFormat = state.localTargetFormat,
                    bitrate = state.localBitrate,
                    outputDirUri = state.outputDirUri
                ),
                onStatus = { status ->
                    _uiState.update { it.copy(localStatusMessage = status) }
                },
                onProgress = { fraction ->
                    _uiState.update { it.copy(localProgressFraction = fraction) }
                }
            )

            val finalMsg = when {
                result.cancelled -> "Conversion cancelled. Completed ${result.succeeded} file(s)."
                result.failed == 0 -> "Successfully converted all ${result.succeeded} file(s)."
                else -> "Failed (${result.succeeded} ok, ${result.failed} failed): ${result.lastError ?: "Unknown error"}"
            }

            _uiState.update {
                it.copy(
                    isConvertingLocal = false,
                    localStatusMessage = finalMsg,
                    errorDialogMessage = if (!result.cancelled && result.failed > 0 && result.lastError != null) {
                        result.lastError
                    } else {
                        it.errorDialogMessage
                    },
                    localProgressFraction = if (!result.cancelled) 1f else it.localProgressFraction
                )
            }
        }
    }

    fun requestCancel() {
        bridge.requestCancel()
        _uiState.update {
            it.copy(
                urlStatusMessage = if (it.isProcessingUrl) "Cancelling after current item..." else it.urlStatusMessage,
                localStatusMessage = if (it.isConvertingLocal) "Cancelling after current item..." else it.localStatusMessage
            )
        }
    }
}
