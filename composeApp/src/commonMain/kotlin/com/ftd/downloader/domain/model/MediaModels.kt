package com.ftd.downloader.domain.model

enum class MainTab(val title: String) {
    URL_DOWNLOADER("URL & Playlist"),
    LOCAL_CONVERTER("Local Converter")
}

enum class DownloadFormat(
    val label: String,
    val shortLabel: String,
    val actionButtonText: String
) {
    VIDEO_MP4(
        label = "Video (MP4)",
        shortLabel = "MP4",
        actionButtonText = "Download Video (MP4)"
    ),
    AUDIO_MP3(
        label = "Audio (MP3)",
        shortLabel = "MP3",
        actionButtonText = "Convert to Audio (MP3)"
    ),
    BOTH_MP4_MP3(
        label = "Both (MP4 + MP3)",
        shortLabel = "Both",
        actionButtonText = "Download & Convert Both (MP4 + MP3)"
    ),
    ORIGINAL(
        label = "Original (No Re-encode)",
        shortLabel = "Original",
        actionButtonText = "Download Original (No Conversion)"
    )
}

enum class AudioBitrate(val kbps: Int) {
    KBPS_128(128),
    KBPS_192(192),
    KBPS_256(256),
    KBPS_320(320);

    val label: String get() = "$kbps kbps"
}

enum class LocalTargetFormat(val extension: String, val label: String) {
    MP3("mp3", "MP3 (Audio)"),
    MP4("mp4", "MP4 (Video)"),
    WAV("wav", "WAV (Audio)")
}

data class LocalMediaFile(
    val id: String,
    val name: String,
    val uriOrPath: String,
    val sizeBytes: Long? = null
)

data class PlaylistPreviewInfo(
    val title: String,
    val isPlaylist: Boolean,
    val totalItems: Int,
    val sampleTracks: List<String>
)

data class ProgressSnapshot(
    val batchFraction: Float = 0f,
    val batchLabel: String = "",
    val itemFraction: Float = 0f,
    val itemLabel: String = "",
    val currentSpeed: String = "",
    val currentEta: String = "",
    val currentFileSize: String = "",
    val currentTitle: String = "",
    val recentLogs: List<String> = emptyList()
)

data class AppUiState(
    val activeTab: MainTab = MainTab.URL_DOWNLOADER,
    val urlInputText: String = "",
    val loadedTxtFileName: String? = null,
    val detectedUrls: List<String> = emptyList(),
    val playlistUrls: List<String> = emptyList(),
    val outputDirDisplay: String = "",
    val outputDirUri: String = "",
    val downloadFormat: DownloadFormat = DownloadFormat.VIDEO_MP4,
    val urlBitrate: AudioBitrate = AudioBitrate.KBPS_192,
    val downloadEntirePlaylist: Boolean = true,
    val createPlaylistSubfolder: Boolean = true,
    val playlistRange: String = "",
    val downloadOnlyOnWifi: Boolean = true,
    val isWifiConnected: Boolean = true,
    val isPaused: Boolean = false,
    val pauseReason: String? = null,
    val showProgressDetails: Boolean = false,
    val urlDetailedLogs: List<String> = emptyList(),
    val isProcessingUrl: Boolean = false,
    val urlStatusMessage: String = "Ready",
    val urlProgress: ProgressSnapshot = ProgressSnapshot(),
    val previewLoading: Boolean = false,
    val playlistPreview: PlaylistPreviewInfo? = null,
    val errorDialogMessage: String? = null,

    // Local File Converter tab state
    val selectedLocalFiles: List<LocalMediaFile> = emptyList(),
    val localTargetFormat: LocalTargetFormat = LocalTargetFormat.MP3,
    val localBitrate: AudioBitrate = AudioBitrate.KBPS_192,
    val isConvertingLocal: Boolean = false,
    val localStatusMessage: String = "Ready",
    val localProgressFraction: Float = 0f
)
