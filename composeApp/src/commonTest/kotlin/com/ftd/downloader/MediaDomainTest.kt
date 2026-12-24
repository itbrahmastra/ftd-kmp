package com.ftd.downloader

import com.ftd.downloader.domain.model.AppUiState
import com.ftd.downloader.domain.model.DownloadFormat
import com.ftd.downloader.domain.model.ProgressSnapshot
import com.ftd.downloader.domain.util.UrlUtils
import com.ftd.downloader.platform.BatchExecutionResult
import com.ftd.downloader.platform.DownloadRequest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MediaDomainTest {

    @Test
    fun testAppUiStateDefaults() {
        val state = AppUiState()
        assertTrue(state.downloadOnlyOnWifi, "downloadOnlyOnWifi should default to true")
        assertTrue(state.isWifiConnected, "isWifiConnected should default to true")
        assertFalse(state.isPaused, "isPaused should default to false")
        assertNull(state.pauseReason, "pauseReason should default to null")
        assertFalse(state.showProgressDetails, "showProgressDetails should default to false")
        assertTrue(state.urlDetailedLogs.isEmpty(), "urlDetailedLogs should default to empty")
    }

    @Test
    fun testProgressSnapshotFields() {
        val snapshot = ProgressSnapshot(
            batchFraction = 0.5f,
            batchLabel = "Playlist: Item 5 of 10",
            itemFraction = 0.8f,
            itemLabel = "80% | 1.5 MiB/s | ETA 00:05",
            currentSpeed = "1.5 MiB/s",
            currentEta = "00:05",
            currentFileSize = "5.2 MiB",
            currentTitle = "Song Title",
            recentLogs = listOf("[download] Destination: song.mp3")
        )

        assertEquals("1.5 MiB/s", snapshot.currentSpeed)
        assertEquals("00:05", snapshot.currentEta)
        assertEquals("5.2 MiB", snapshot.currentFileSize)
        assertEquals("Song Title", snapshot.currentTitle)
        assertEquals(1, snapshot.recentLogs.size)
    }

    @Test
    fun testDownloadRequestAndBatchExecutionResult() {
        val request = DownloadRequest(
            urls = listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ"),
            format = DownloadFormat.AUDIO_MP3,
            bitrate = com.ftd.downloader.domain.model.AudioBitrate.KBPS_192,
            outputDirUri = "Downloads/FTDv2",
            downloadEntirePlaylist = true,
            createPlaylistSubfolder = true,
            playlistRange = "1-10",
            downloadOnlyOnWifi = true
        )
        assertTrue(request.downloadOnlyOnWifi)

        val pausedResult = BatchExecutionResult(
            succeeded = 2,
            failed = 0,
            cancelled = false,
            paused = true,
            lastError = "Wi-Fi disconnected"
        )
        assertTrue(pausedResult.paused)
        assertEquals(2, pausedResult.succeeded)
    }

    @Test
    fun testUrlUtilsPlaylistDetection() {
        assertTrue(UrlUtils.isPlaylistUrl("https://www.youtube.com/playlist?list=PL12345"))
        assertTrue(UrlUtils.isPlaylistUrl("https://www.youtube.com/watch?v=abc&list=PL12345"))
        assertFalse(UrlUtils.isPlaylistUrl("https://www.youtube.com/watch?v=abc"))

        val cleanUrl = UrlUtils.resolveCleanPlaylistUrl("https://www.youtube.com/watch?v=abc&list=PL12345")
        assertEquals("https://www.youtube.com/playlist?list=PL12345", cleanUrl)
    }

    @Test
    fun testUrlUtilsSanitizeFolderName() {
        assertEquals("My_Playlist", UrlUtils.sanitizeFolderName("My/Playlist"))
        assertEquals("Playlist", UrlUtils.sanitizeFolderName("   "))
        assertEquals("Rock__Pop", UrlUtils.sanitizeFolderName("Rock:*Pop"))
    }

    @Test
    fun testUrlUtilsCleanFileName() {
        assertEquals("Song_Title.mp3", UrlUtils.cleanFileName("%02dSong_Title.mp3"))
        assertEquals("Song_Title.mp3", UrlUtils.cleanFileName("%20dSong_Title.mp3"))
        assertEquals("Song_Title.mp3", UrlUtils.cleanFileName("%02d - Song_Title.mp3"))
        assertEquals("Song_Title.mp3", UrlUtils.cleanFileName("%d_Song_Title.mp3"))
        assertEquals("Song_Title.mp3", UrlUtils.cleanFileName("Song_Title.mp3"))
    }

    @Test
    fun testFfmpegProgressParser() {
        val durationLine = "  Duration: 01:23:45.67, start: 0.000000, bitrate: 128 kb/s"
        val dur = com.ftd.downloader.domain.util.FfmpegProgressParser.parseDurationSeconds(durationLine)
        assertEquals(5025.67, dur)

        val progressLine = "size=   14520kB time=00:20:56.42 bitrate= 192.0kbits/s speed=15.4x"
        val progress = com.ftd.downloader.domain.util.FfmpegProgressParser.calculateProgress(progressLine, dur)
        kotlin.test.assertNotNull(progress)
        assertEquals("15.4x", progress.speedText)
        assertEquals("00:20:56", progress.currentTimeText)
        assertEquals("01:23:45", progress.totalDurationText)
        assertTrue(progress.percentage in 24..26)
        assertTrue(progress.summaryText.contains("Converting: 25%"))
        assertTrue(progress.summaryText.contains("15.4x"))
        assertTrue(progress.etaText.isNotBlank())
    }
}
