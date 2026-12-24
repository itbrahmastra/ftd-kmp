package com.ftd.downloader.platform

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import com.ftd.downloader.domain.model.DownloadFormat
import com.ftd.downloader.domain.model.LocalMediaFile
import com.ftd.downloader.domain.model.LocalTargetFormat
import com.ftd.downloader.domain.model.PlaylistPreviewInfo
import com.ftd.downloader.domain.model.ProgressSnapshot
import com.ftd.downloader.domain.util.FfmpegProgressParser
import com.ftd.downloader.domain.util.UrlUtils
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class AndroidPlatformBridge(
    private val activity: ComponentActivity
) : PlatformBridge {

    override val platformLabel: String = "Android"

    private val cancelRequested = AtomicBoolean(false)
    private val pauseRequested = AtomicBoolean(false)
    private var currentProcessId: String? = null
    private var activeFfmpegProcess: Process? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val initMutex = Mutex()
    private var ytdlReady = false
    private var ffmpegReady = false
    private var ytdlUpdated = false

    init {
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                recoverOrphanedCacheFiles(MEDIA_STORE_DEFAULT_URI)
            }
        }
    }

    private var pendingTxtPicker: CompletableDeferred<PickedTextFile?>? = null
    private var pendingMediaPicker: CompletableDeferred<List<LocalMediaFile>>? = null
    private var pendingDirPicker: CompletableDeferred<PickedDirectory?>? = null

    private val txtLauncher: ActivityResultLauncher<Array<String>> =
        activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val deferred = pendingTxtPicker
            pendingTxtPicker = null
            if (uri == null) {
                deferred?.complete(null)
                return@registerForActivityResult
            }
            val name = queryDisplayName(uri) ?: "urls.txt"
            val text = activity.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
            deferred?.complete(PickedTextFile(fileName = name, content = text))
        }

    private val mediaLauncher: ActivityResultLauncher<Array<String>> =
        activity.registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            val deferred = pendingMediaPicker
            pendingMediaPicker = null
            val files = uris.map { uri ->
                val displayName = queryDisplayName(uri) ?: uri.lastPathSegment ?: "media_file"
                LocalMediaFile(
                    id = UUID.randomUUID().toString(),
                    name = displayName,
                    uriOrPath = uri.toString()
                )
            }
            deferred?.complete(files)
        }

    private val dirLauncher: ActivityResultLauncher<Uri?> =
        activity.registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            val deferred = pendingDirPicker
            pendingDirPicker = null
            if (uri == null) {
                deferred?.complete(null)
                return@registerForActivityResult
            }
            val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { activity.contentResolver.takePersistableUriPermission(uri, takeFlags) }
            deferred?.complete(
                PickedDirectory(
                    displayPath = uri.lastPathSegment ?: uri.toString(),
                    uriOrPath = uri.toString()
                )
            )
        }

    override fun getDefaultDirectory(): PickedDirectory {
        return PickedDirectory(
            displayPath = "Downloads/FTDv2",
            uriOrPath = MEDIA_STORE_DEFAULT_URI
        )
    }

    override suspend fun readClipboardText(): String? = withContext(Dispatchers.Main) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val clip = clipboard?.primaryClip ?: return@withContext null
        if (clip.itemCount > 0) clip.getItemAt(0).coerceToText(activity)?.toString() else null
    }

    override suspend fun pickTextFile(): PickedTextFile? {
        val deferred = CompletableDeferred<PickedTextFile?>()
        pendingTxtPicker = deferred
        txtLauncher.launch(arrayOf("text/plain", "*/*"))
        return deferred.await()
    }

    override suspend fun pickMediaFiles(): List<LocalMediaFile> {
        val deferred = CompletableDeferred<List<LocalMediaFile>>()
        pendingMediaPicker = deferred
        mediaLauncher.launch(arrayOf("video/*", "audio/*"))
        return deferred.await()
    }

    override suspend fun pickOutputDirectory(): PickedDirectory? {
        val deferred = CompletableDeferred<PickedDirectory?>()
        pendingDirPicker = deferred
        dirLauncher.launch(null)
        return deferred.await()
    }

    override fun openOutputDirectory(uriOrPath: String): Boolean {
        return runCatching {
            val intent = if (uriOrPath.startsWith("content://")) {
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse(uriOrPath), "vnd.android.document/directory")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            } else {
                Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            activity.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    override fun isFfmpegAvailable(): Boolean = true

    private suspend fun ensureInitialized(
        updateYtDlp: Boolean = false,
        onStatus: ((String) -> Unit)? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        initMutex.withLock {
            val appCtx = activity.applicationContext
            if (!ytdlReady) {
                val initRes = runCatching {
                    YoutubeDL.getInstance().init(appCtx)
                    ytdlReady = true
                }
                if (initRes.isFailure) {
                    return@withContext Result.failure(
                        IllegalStateException("YoutubeDL init failed: ${initRes.exceptionOrNull()?.message}")
                    )
                }
            }

            if (!ffmpegReady) {
                val ffRes = runCatching {
                    FFmpeg.getInstance().init(appCtx)
                    ffmpegReady = true
                }
                if (ffRes.isFailure) {
                    return@withContext Result.failure(
                        IllegalStateException("FFmpeg init failed: ${ffRes.exceptionOrNull()?.message}")
                    )
                }
            }

            if (updateYtDlp && !ytdlUpdated) {
                onStatus?.invoke("Updating yt-dlp extractor...")
                runCatching {
                    YoutubeDL.getInstance().updateYoutubeDL(appCtx, YoutubeDL.UpdateChannel.STABLE)
                }
                ytdlUpdated = true
            }

            Result.success(Unit)
        }
    }

    override suspend fun inspectPlaylist(url: String): Result<PlaylistPreviewInfo> = withContext(Dispatchers.IO) {
        val initRes = ensureInitialized(updateYtDlp = true)
        if (initRes.isFailure) return@withContext Result.failure(initRes.exceptionOrNull()!!)

        runCatching {
            val req = YoutubeDLRequest(url).apply {
                addOption("--flat-playlist")
                addOption("--dump-single-json")
                addOption("--no-warnings")
            }
            val resp = YoutubeDL.getInstance().execute(req, null, null)
            val json = org.json.JSONObject(resp.out)
            val isPlaylist = json.optString("_type") == "playlist"
            val title = json.optString("title", if (isPlaylist) "Playlist" else "Single Video")
            val entries = json.optJSONArray("entries")
            val total = entries?.length() ?: 1
            val samples = buildList {
                if (entries != null) {
                    for (i in 0 until minOf(5, entries.length())) {
                        val item = entries.optJSONObject(i)
                        add(item?.optString("title", "Untitled") ?: "Untitled")
                    }
                }
            }
            PlaylistPreviewInfo(
                title = title,
                isPlaylist = isPlaylist,
                totalItems = total,
                sampleTracks = samples
            )
        }
    }

    private data class DownloadTargetItem(
        val url: String,
        val title: String,
        val playlistTitle: String? = null,
        val playlistIndex: Int? = null,
        val totalInPlaylist: Int? = null
    )

    private suspend fun resolveDownloadTargets(
        request: DownloadRequest,
        onStatus: (String) -> Unit
    ): List<DownloadTargetItem> = withContext(Dispatchers.IO) {
        val targets = mutableListOf<DownloadTargetItem>()
        for (rawUrl in request.urls) {
            if (cancelRequested.get() || pauseRequested.get()) break
            val isPl = UrlUtils.isPlaylistUrl(rawUrl)
            if (!isPl || !request.downloadEntirePlaylist) {
                targets.add(
                    DownloadTargetItem(
                        url = rawUrl,
                        title = rawUrl
                    )
                )
                continue
            }

            // Extract playlist items via --flat-playlist --dump-single-json
            val cleanUrl = UrlUtils.resolveCleanPlaylistUrl(rawUrl)
            onStatus("Extracting playlist entries for ${cleanUrl.take(40)}...")
            val req = YoutubeDLRequest(cleanUrl).apply {
                addOption("--flat-playlist")
                addOption("--dump-single-json")
                addOption("--no-warnings")
            }
            val ytdlResult = runCatching {
                YoutubeDL.getInstance().execute(req, null, null)
            }.getOrNull()

            if (ytdlResult != null && !ytdlResult.out.isNullOrBlank()) {
                val json = runCatching { org.json.JSONObject(ytdlResult.out) }.getOrNull()
                val plTitle = json?.optString("title")?.ifBlank { "Playlist" } ?: "Playlist"
                val entries = json?.optJSONArray("entries")
                if (entries != null && entries.length() > 0) {
                    val plItems = mutableListOf<DownloadTargetItem>()
                    for (i in 0 until entries.length()) {
                        val entry = entries.optJSONObject(i) ?: continue
                        val id = entry.optString("id")
                        val entryUrl = entry.optString("url")
                        val fullUrl = when {
                            entryUrl.startsWith("http") -> entryUrl
                            id.isNotBlank() -> "https://www.youtube.com/watch?v=$id"
                            else -> entryUrl
                        }
                        if (fullUrl.isNotBlank()) {
                            val trackTitle = entry.optString("title").ifBlank { "Track ${i + 1}" }
                            plItems.add(
                                DownloadTargetItem(
                                    url = fullUrl,
                                    title = trackTitle,
                                    playlistTitle = plTitle,
                                    playlistIndex = i + 1,
                                    totalInPlaylist = entries.length()
                                )
                            )
                        }
                    }

                    val filtered = applyPlaylistRange(plItems, request.playlistRange)
                    targets.addAll(if (filtered.isNotEmpty()) filtered else plItems)
                    continue
                }
            }

            // Fallback if flat-playlist fails: add original url
            targets.add(
                DownloadTargetItem(
                    url = cleanUrl,
                    title = "Playlist"
                )
            )
        }
        targets
    }

    private fun applyPlaylistRange(items: List<DownloadTargetItem>, range: String): List<DownloadTargetItem> {
        if (range.isBlank()) return items
        val indices = mutableSetOf<Int>()
        for (part in range.split(",")) {
            val trimmed = part.trim()
            if (trimmed.contains("-")) {
                val bounds = trimmed.split("-")
                val start = bounds.getOrNull(0)?.trim()?.toIntOrNull() ?: 1
                val end = bounds.getOrNull(1)?.trim()?.toIntOrNull() ?: items.size
                for (idx in start..end) indices.add(idx)
            } else {
                trimmed.toIntOrNull()?.let { indices.add(it) }
            }
        }
        if (indices.isEmpty()) return items
        return items.filter { it.playlistIndex in indices }
    }

    private fun recoverOrphanedCacheFiles(destinationUri: String): Int {
        var count = 0
        val cache = activity.cacheDir ?: return 0
        val folders = cache.listFiles { f -> f.isDirectory && f.name.startsWith("ftd_dl_") } ?: return 0
        for (folder in folders) {
            val files = folder.walkTopDown()
                .filter { it.isFile && it.length() > 0L && !it.name.endsWith(".part") && !it.name.endsWith(".temp") }
                .toList()
            for (file in files) {
                val relSub = file.parentFile?.relativeToOrSelf(folder)?.path?.takeIf { it.isNotBlank() && it != "." }
                val ok = runCatching {
                    exportFileToDestination(file, destinationUri, relSub)
                    true
                }.getOrDefault(false)
                if (ok) {
                    count++
                    file.delete()
                }
            }
            runCatching { folder.deleteRecursively() }
        }
        return count
    }

    override suspend fun executeUrlDownloads(
        request: DownloadRequest,
        onStatus: (String) -> Unit,
        onProgress: (ProgressSnapshot) -> Unit
    ): BatchExecutionResult = withContext(Dispatchers.IO) {
        cancelRequested.set(false)
        pauseRequested.set(false)

        if (request.downloadOnlyOnWifi && !isWifiConnected()) {
            onStatus("Paused: Wi-Fi connection required. Waiting for Wi-Fi...")
            return@withContext BatchExecutionResult(
                succeeded = 0,
                failed = 0,
                cancelled = false,
                paused = true,
                lastError = "Wi-Fi not connected. Download only on Wi-Fi is enabled."
            )
        }

        // Recover and export any orphaned files left behind in cache from previous interrupted sessions!
        val recoveredCount = recoverOrphanedCacheFiles(request.outputDirUri)
        if (recoveredCount > 0) {
            onStatus("Exported $recoveredCount recovered file(s) from previous session.")
        }

        FtdBackgroundService.start(
            context = activity,
            title = "FTD v2 Downloading",
            content = "Preparing ${request.urls.size} item(s)...",
            onCancel = { requestCancel() }
        )
        try {
            onStatus("Initializing download engine...")
            val initRes = ensureInitialized(updateYtDlp = true, onStatus = onStatus)
            if (initRes.isFailure) {
                val err = initRes.exceptionOrNull()?.message ?: "Engine initialization failed"
                return@withContext BatchExecutionResult(
                    succeeded = 0,
                    failed = request.urls.size,
                    cancelled = false,
                    lastError = err
                )
            }

            val ffmpegExe = resolveFfmpegExecutable()
            val targets = resolveDownloadTargets(request, onStatus)
            val total = targets.size
            if (total == 0) {
                return@withContext BatchExecutionResult(succeeded = 0, failed = 0, cancelled = false)
            }

            var succeeded = 0
            var failed = 0
            var lastError: String? = null
            val rollingLogs = ArrayDeque<String>()
            val speedRegex = Regex("""at\s+([\d.]+\s*[kMG]?i?B/s)""")
            val etaRegex = Regex("""ETA\s+([\d:]+)""")
            val sizeRegex = Regex("""of\s+(~?[\d.]+\s*[kMG]?i?B)""")

            for ((index, target) in targets.withIndex()) {
                if (cancelRequested.get()) break
                if (pauseRequested.get() || (request.downloadOnlyOnWifi && !isWifiConnected())) {
                    lastError = "Download paused"
                    break
                }

                val itemNum = index + 1
                val trackDisplay = if (target.playlistIndex != null) {
                    "${target.playlistIndex}. ${target.title}"
                } else {
                    target.title
                }

                val batchLabelText = if (target.playlistTitle != null) {
                    "${target.playlistTitle}: Item $itemNum of $total"
                } else {
                    "Queue: Item $itemNum of $total"
                }

                onStatus("[$itemNum/$total] Downloading $trackDisplay...")
                onProgress(
                    ProgressSnapshot(
                        batchFraction = index.toFloat() / total.toFloat(),
                        batchLabel = batchLabelText,
                        itemFraction = 0f,
                        itemLabel = "Connecting...",
                        currentTitle = trackDisplay,
                        recentLogs = synchronized(rollingLogs) { rollingLogs.toList() }
                    )
                )

                // Stage inside app cacheDir so yt-dlp & ffmpeg have unrestricted POSIX write access
                val stageDir = File(activity.cacheDir, "ftd_dl_${System.currentTimeMillis()}_$itemNum").apply {
                    mkdirs()
                }

                val processId = "ftd_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}_$itemNum"
                runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
                currentProcessId = processId

                val template = File(stageDir, "%(title).120B.%(ext)s").absolutePath

                val ytdlReq = YoutubeDLRequest(target.url).apply {
                    addOption("-o", template)
                    addOption("--no-mtime")
                    addOption("--restrict-filenames")
                    addOption("--no-playlist")
                    if (ffmpegExe != null) {
                        addOption("--ffmpeg-location", ffmpegExe.absolutePath)
                    }

                    when (request.format) {
                        DownloadFormat.AUDIO_MP3 -> {
                            addOption("-x")
                            addOption("--audio-format", "mp3")
                            addOption("--audio-quality", "${request.bitrate.kbps}K")
                        }
                        DownloadFormat.VIDEO_MP4, DownloadFormat.BOTH_MP4_MP3 -> {
                            addOption("-f", "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/bestvideo+bestaudio/best")
                            addOption("--merge-output-format", "mp4")
                        }
                        DownloadFormat.ORIGINAL -> {
                            addOption("-f", "bestvideo+bestaudio/best")
                        }
                    }
                }

                var currentSpeed = ""
                var currentEta = ""
                var currentFileSize = ""

                val result = runCatching {
                    YoutubeDL.getInstance().execute(ytdlReq, processId) { progress, etaInSeconds, line ->
                        val cleanLine = UrlUtils.cleanAnsi(line).trim()
                        if (cleanLine.isNotBlank()) {
                            synchronized(rollingLogs) {
                                if (rollingLogs.size >= 80) rollingLogs.removeFirst()
                                rollingLogs.addLast(cleanLine)
                            }
                        }

                        val ffmpegProgress = FfmpegProgressParser.calculateProgress(cleanLine, null)
                        val isConverting = cleanLine.startsWith("[ExtractAudio]") ||
                            cleanLine.startsWith("[ffmpeg]") ||
                            cleanLine.startsWith("[Fixup") ||
                            ffmpegProgress != null

                        speedRegex.find(cleanLine)?.let { currentSpeed = it.groupValues[1] }
                        etaRegex.find(cleanLine)?.let { currentEta = it.groupValues[1] }
                        sizeRegex.find(cleanLine)?.let { currentFileSize = it.groupValues[1] }

                        val pct = progress.coerceIn(0f, 100f)
                        val speedPart = if (currentSpeed.isNotBlank()) " | $currentSpeed" else ""
                        val etaPart = if (currentEta.isNotBlank()) " | ETA $currentEta" else if (etaInSeconds > 0) " | ETA ${etaInSeconds}s" else ""
                        val sizePart = if (currentFileSize.isNotBlank()) " of $currentFileSize" else ""
                        val itemText = if (isConverting) {
                            if (ffmpegProgress != null && ffmpegProgress.currentTimeText.isNotBlank()) {
                                "Converting to MP3: ${ffmpegProgress.currentTimeText}$speedPart"
                            } else {
                                "Converting to MP3: ${cleanLine.take(40)}"
                            }
                        } else {
                            "${pct.toInt()}%$sizePart$speedPart$etaPart"
                        }

                        onProgress(
                            ProgressSnapshot(
                                batchFraction = (index.toFloat() + (pct / 100f)) / total.toFloat(),
                                batchLabel = batchLabelText,
                                itemFraction = if (isConverting) 0.95f else pct / 100f,
                                itemLabel = itemText,
                                currentSpeed = currentSpeed,
                                currentEta = if (currentEta.isNotBlank()) currentEta else if (etaInSeconds > 0) "${etaInSeconds}s" else "",
                                currentFileSize = currentFileSize,
                                currentTitle = trackDisplay,
                                recentLogs = synchronized(rollingLogs) { rollingLogs.toList() }
                            )
                        )
                        FtdBackgroundService.update(
                            context = activity,
                            title = if (isConverting) "FTD v2 Converting ($itemNum/$total)" else "FTD v2 Downloading ($itemNum/$total)",
                            content = "$trackDisplay: $itemText",
                            progressPercent = pct.toInt()
                        )
                    }

                    // If BOTH_MP4_MP3, convert each staged video file to MP3 with FFmpeg before export
                    if (request.format == DownloadFormat.BOTH_MP4_MP3 && !cancelRequested.get() && !pauseRequested.get()) {
                        val stagedVideos = stageDir.walkTopDown()
                            .filter { it.isFile && it.extension.lowercase() in setOf("mp4", "mkv", "webm", "m4v", "ts") }
                            .toList()
                        for (videoFile in stagedVideos) {
                            if (cancelRequested.get() || pauseRequested.get()) break
                            val mp3File = File(videoFile.parentFile, "${videoFile.nameWithoutExtension}.mp3")
                            onStatus("[$itemNum/$total] Converting ${videoFile.name} to MP3...")
                            runFfmpeg(
                                listOf(
                                    "-y", "-i", videoFile.absolutePath,
                                    "-vn", "-c:a", "libmp3lame", "-b:a", "${request.bitrate.kbps}k",
                                    mp3File.absolutePath
                                )
                            ) { ffmpegProg, rawLine ->
                                synchronized(rollingLogs) {
                                    if (rollingLogs.size >= 80) rollingLogs.removeFirst()
                                    rollingLogs.addLast(rawLine)
                                }
                                val convText = "${ffmpegProg.summaryText} (${videoFile.name})"
                                onStatus("[$itemNum/$total] $convText")
                                onProgress(
                                    ProgressSnapshot(
                                        batchFraction = (index.toFloat() + (ffmpegProg.fraction * 0.5f + 0.5f)) / total.toFloat(),
                                        batchLabel = batchLabelText,
                                        itemFraction = ffmpegProg.fraction,
                                        itemLabel = convText,
                                        currentSpeed = ffmpegProg.speedText,
                                        currentEta = ffmpegProg.etaText,
                                        currentFileSize = ffmpegProg.sizeText,
                                        currentTitle = trackDisplay,
                                        recentLogs = synchronized(rollingLogs) { rollingLogs.toList() }
                                    )
                                )
                                FtdBackgroundService.update(
                                    context = activity,
                                    title = "FTD v2 Converting ($itemNum/$total)",
                                    content = "$trackDisplay: $convText",
                                    progressPercent = ffmpegProg.percentage
                                )
                            }
                        }
                    }

                    // Immediately export the finished files for this item!
                    val stagedFiles = stageDir.walkTopDown()
                        .filter { it.isFile && it.length() > 0L && !it.name.endsWith(".part") && !it.name.endsWith(".temp") }
                        .toList()
                    if (stagedFiles.isEmpty()) {
                        error("No output files produced for ${target.title}")
                    }

                    val playlistSubfolder = if (request.createPlaylistSubfolder && target.playlistTitle != null) {
                        UrlUtils.sanitizeFolderName(target.playlistTitle)
                    } else null

                    onStatus("[$itemNum/$total] Saving ${stagedFiles.size} file(s)...")
                    for (file in stagedFiles) {
                        exportFileToDestination(
                            sourceFile = file,
                            destinationUri = request.outputDirUri,
                            subfolder = playlistSubfolder
                        )
                    }
                }

                // If any completed files remain in stageDir even after failure/pause, export them
                if (result.isFailure && !cancelRequested.get()) {
                    val remainingFiles = stageDir.walkTopDown()
                        .filter { it.isFile && it.length() > 0L && !it.name.endsWith(".part") && !it.name.endsWith(".temp") }
                        .toList()
                    val playlistSubfolder = if (request.createPlaylistSubfolder && target.playlistTitle != null) {
                        UrlUtils.sanitizeFolderName(target.playlistTitle)
                    } else null
                    for (file in remainingFiles) {
                        runCatching {
                            exportFileToDestination(file, request.outputDirUri, playlistSubfolder)
                        }
                    }
                }

                // Only clean up stageDir if not paused mid-download
                if (!pauseRequested.get()) {
                    stageDir.deleteRecursively()
                }

                if (result.isSuccess) {
                    succeeded++
                } else {
                    if (pauseRequested.get() || (request.downloadOnlyOnWifi && !isWifiConnected())) {
                        lastError = "Download paused"
                        break
                    } else if (cancelRequested.get()) {
                        break
                    } else {
                        failed++
                        val err = result.exceptionOrNull()?.message?.take(180) ?: "Download failed"
                        lastError = err
                        onStatus("Error on item $itemNum: $err")
                    }
                }
            }

            currentProcessId = null
            val isPaused = pauseRequested.get() || (request.downloadOnlyOnWifi && !isWifiConnected())
            BatchExecutionResult(
                succeeded = succeeded,
                failed = failed,
                cancelled = cancelRequested.get(),
                paused = isPaused,
                lastError = lastError
            )
        } finally {
            currentProcessId?.let { id ->
                runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
            }
            currentProcessId = null
            FtdBackgroundService.stop(activity)
        }
    }

    override suspend fun executeLocalConversions(
        request: LocalConvertRequest,
        onStatus: (String) -> Unit,
        onProgress: (Float) -> Unit
    ): BatchExecutionResult = withContext(Dispatchers.IO) {
        cancelRequested.set(false)
        FtdBackgroundService.start(
            context = activity,
            title = "FTD v2 Converting",
            content = "Converting ${request.files.size} local file(s)...",
            onCancel = { requestCancel() }
        )
        try {
            onStatus("Initializing FFmpeg engine...")
            val initRes = ensureInitialized(updateYtDlp = false, onStatus = onStatus)
            if (initRes.isFailure) {
                val err = initRes.exceptionOrNull()?.message ?: "FFmpeg initialization failed"
                return@withContext BatchExecutionResult(
                    succeeded = 0,
                    failed = request.files.size,
                    cancelled = false,
                    lastError = err
                )
            }

        val total = request.files.size
        var succeeded = 0
        var failed = 0
        var lastError: String? = null

        for ((index, mediaFile) in request.files.withIndex()) {
            if (cancelRequested.get()) break
            val itemNum = index + 1
            val pct = ((index.toFloat() / total.toFloat()) * 100).toInt()
            onProgress(index.toFloat() / total.toFloat())
            val statusMsg = "[$itemNum/$total] Converting ${mediaFile.name} -> ${request.targetFormat.extension.uppercase()}..."
            onStatus(statusMsg)
            FtdBackgroundService.update(
                context = activity,
                title = "FTD v2 Converting ($itemNum/$total)",
                content = statusMsg,
                progressPercent = pct
            )

            val stageDir = File(activity.cacheDir, "ftd_conv_${System.currentTimeMillis()}_$itemNum").apply {
                mkdirs()
            }

            val runResult = runCatching {
                val inputFile = copyMediaFileToDir(mediaFile, stageDir)
                    ?: error("Could not read selected file: ${mediaFile.name}")
                val baseName = mediaFile.name.substringBeforeLast(".").ifBlank { "converted_$itemNum" }
                val outputFile = File(stageDir, "$baseName.${request.targetFormat.extension}")

                val ffmpegArgs = when (request.targetFormat) {
                    LocalTargetFormat.MP3 -> listOf(
                        "-y", "-i", inputFile.absolutePath,
                        "-vn", "-c:a", "libmp3lame", "-b:a", "${request.bitrate.kbps}k",
                        outputFile.absolutePath
                    )
                    LocalTargetFormat.WAV -> listOf(
                        "-y", "-i", inputFile.absolutePath,
                        "-vn", "-c:a", "pcm_s16le",
                        outputFile.absolutePath
                    )
                    LocalTargetFormat.MP4 -> listOf(
                        "-y", "-i", inputFile.absolutePath,
                        "-c:v", "libx264", "-preset", "veryfast", "-crf", "23",
                        "-c:a", "aac", "-b:a", "192k",
                        outputFile.absolutePath
                    )
                }

                runFfmpeg(ffmpegArgs) { ffmpegProg, rawLine ->
                    val overallFraction = (index.toFloat() + ffmpegProg.fraction) / total.toFloat()
                    onProgress(overallFraction)
                    if (ffmpegProg.summaryText.isNotBlank()) {
                        onStatus("[$itemNum/$total] ${ffmpegProg.summaryText}")
                    }
                    FtdBackgroundService.update(
                        context = activity,
                        title = "FTD v2 Converting ($itemNum/$total)",
                        content = "${mediaFile.name}: ${ffmpegProg.summaryText}",
                        progressPercent = (overallFraction * 100).toInt()
                    )
                }

                if (!outputFile.exists() || outputFile.length() == 0L) {
                    error("FFmpeg finished without producing ${outputFile.name}")
                }

                onStatus("[$itemNum/$total] Saving ${outputFile.name}...")
                exportFileToDestination(
                    sourceFile = outputFile,
                    destinationUri = request.outputDirUri,
                    subfolder = null
                )
            }

            stageDir.deleteRecursively()

            if (runResult.isSuccess) {
                succeeded++
            } else {
                failed++
                lastError = runResult.exceptionOrNull()?.message?.take(220) ?: "Conversion failed"
                onStatus("Error converting ${mediaFile.name}: $lastError")
            }
        }

        BatchExecutionResult(
            succeeded = succeeded,
            failed = failed,
            cancelled = cancelRequested.get(),
            lastError = lastError
        )
        } finally {
            FtdBackgroundService.stop(activity)
        }
    }

    override fun requestCancel() {
        cancelRequested.set(true)
        currentProcessId?.let { id ->
            runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        }
        activeFfmpegProcess?.let { proc ->
            runCatching { proc.destroy() }
        }
    }

    override fun pauseActiveDownload() {
        pauseRequested.set(true)
        currentProcessId?.let { id ->
            runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        }
        activeFfmpegProcess?.let { proc ->
            runCatching { proc.destroy() }
        }
    }

    override fun resumeActiveDownload() {
        pauseRequested.set(false)
        cancelRequested.set(false)
    }

    override suspend fun copyToClipboard(text: String): Boolean = withContext(Dispatchers.Main) {
        runCatching {
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = ClipData.newPlainText("FTD Logs", text)
            clipboard.setPrimaryClip(clip)
            true
        }.getOrDefault(false)
    }

    override fun isWifiConnected(): Boolean {
        val cm = activity.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun setWifiStateListener(listener: ((isWifi: Boolean) -> Unit)?) {
        val cm = activity.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        networkCallback?.let {
            runCatching { cm.unregisterNetworkCallback(it) }
            networkCallback = null
        }
        if (listener != null) {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    val isWifi = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) &&
                        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    activity.runOnUiThread {
                        listener(isWifi)
                    }
                }

                override fun onLost(network: Network) {
                    activity.runOnUiThread {
                        listener(false)
                    }
                }
            }
            networkCallback = callback
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    cm.registerDefaultNetworkCallback(callback)
                } else {
                    val request = NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build()
                    cm.registerNetworkCallback(request, callback)
                }
            }
        }
    }

    private fun resolveFfmpegExecutable(): File? {
        val nativeDir = File(activity.applicationInfo.nativeLibraryDir)
        val directCandidates = listOf(
            File(nativeDir, "libffmpeg.bin.so"),
            File(nativeDir, "libffmpeg.so")
        )
        directCandidates.firstOrNull { it.exists() && it.canExecute() }?.let { return it }

        val unpackedRoot = File(activity.noBackupFilesDir, "youtubedl-android")
        if (unpackedRoot.exists()) {
            unpackedRoot.walkTopDown()
                .firstOrNull { it.isFile && it.name == "ffmpeg" && it.canExecute() }
                ?.let { return it }
        }
        return directCandidates.firstOrNull { it.exists() }
    }

    private fun runFfmpeg(
        args: List<String>,
        onProgress: ((progress: FfmpegProgressParser.FfmpegProgress, rawLine: String) -> Unit)? = null
    ) {
        val ffmpegBin = resolveFfmpegExecutable()
            ?: error("Bundled FFmpeg binary not found. Ensure android:extractNativeLibs=\"true\" is set.")

        ffmpegBin.setExecutable(true, true)

        val nativeLibDir = activity.applicationInfo.nativeLibraryDir
        val extraLibDirs = buildList {
            add(nativeLibDir)
            ffmpegBin.parentFile?.let { binParent ->
                val siblingLib = File(binParent.parentFile, "lib")
                if (siblingLib.exists()) add(siblingLib.absolutePath)
            }
            val unpackedRoot = File(activity.noBackupFilesDir, "youtubedl-android")
            if (unpackedRoot.exists()) {
                unpackedRoot.walkTopDown()
                    .filter { it.isDirectory && it.name == "lib" }
                    .forEach { add(it.absolutePath) }
            }
        }.distinct().joinToString(File.pathSeparator)

        val process = ProcessBuilder(listOf(ffmpegBin.absolutePath) + args).apply {
            environment()["LD_LIBRARY_PATH"] = extraLibDirs
            redirectErrorStream(true)
        }.start()

        activeFfmpegProcess = process
        var totalDurationSec: Double? = null
        val outputTail = process.inputStream.bufferedReader().use { reader ->
            val lines = ArrayDeque<String>()
            reader.forEachLine { line ->
                val trimmed = line.trim()
                if (trimmed.isNotBlank()) {
                    if (lines.size >= 12) lines.removeFirst()
                    lines.addLast(trimmed)

                    if (totalDurationSec == null) {
                        FfmpegProgressParser.parseDurationSeconds(trimmed)?.let { dur ->
                            totalDurationSec = dur
                        }
                    }

                    val progress = FfmpegProgressParser.calculateProgress(trimmed, totalDurationSec)
                    if (progress != null) {
                        onProgress?.invoke(progress, trimmed)
                    } else if (onProgress != null && (trimmed.startsWith("[") || trimmed.contains("Duration:") || trimmed.contains("Stream #"))) {
                        onProgress.invoke(
                            FfmpegProgressParser.FfmpegProgress(
                                fraction = 0f,
                                percentage = 0,
                                currentTimeText = "",
                                totalDurationText = totalDurationSec?.let { FfmpegProgressParser.formatSeconds(it) } ?: "",
                                speedText = "",
                                etaText = "",
                                sizeText = "",
                                summaryText = trimmed
                            ),
                            trimmed
                        )
                    }
                }
            }
            lines.joinToString(" | ")
        }
        val exitCode = process.waitFor()
        activeFfmpegProcess = null

        if (exitCode != 0) {
            error("FFmpeg failed (code $exitCode): ${outputTail.takeLast(180)}")
        }
    }

    private fun exportFileToDestination(
        sourceFile: File,
        destinationUri: String,
        subfolder: String?
    ) {
        val displayName = UrlUtils.cleanFileName(sourceFile.name)
        val mimeType = guessMimeType(sourceFile.extension)
        if (destinationUri.startsWith("content://")) {
            writeToSafTree(
                treeUri = Uri.parse(destinationUri),
                sourceFile = sourceFile,
                displayName = displayName,
                mimeType = mimeType,
                subfolder = subfolder
            )
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relPath = buildString {
                append(Environment.DIRECTORY_DOWNLOADS)
                append("/FTDv2")
                if (!subfolder.isNullOrBlank()) {
                    append("/")
                    append(UrlUtils.sanitizeFolderName(subfolder))
                }
                append("/")
            }
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, relPath)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = activity.contentResolver
            val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore failed to create $displayName")
            resolver.openOutputStream(itemUri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Failed to open MediaStore stream for $displayName")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(itemUri, values, null, null)
        } else {
            val baseDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "FTDv2"
            )
            val targetDir = if (!subfolder.isNullOrBlank()) {
                File(baseDir, UrlUtils.sanitizeFolderName(subfolder))
            } else {
                baseDir
            }
            targetDir.mkdirs()
            sourceFile.copyTo(File(targetDir, displayName), overwrite = true)
        }
    }

    private fun writeToSafTree(
        treeUri: Uri,
        sourceFile: File,
        displayName: String,
        mimeType: String,
        subfolder: String?
    ) {
        val resolver = activity.contentResolver
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        var targetParentDocUri = DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            rootDocId
        )

        if (!subfolder.isNullOrBlank()) {
            val safeName = UrlUtils.sanitizeFolderName(subfolder)
            val existingChild = findChildDocument(treeUri, rootDocId, safeName)
            targetParentDocUri = existingChild ?: DocumentsContract.createDocument(
                resolver,
                targetParentDocUri,
                DocumentsContract.Document.MIME_TYPE_DIR,
                safeName
            ) ?: targetParentDocUri
        }

        val docUri = DocumentsContract.createDocument(
            resolver,
            targetParentDocUri,
            mimeType,
            displayName
        ) ?: error("Could not create document '$displayName' in selected folder")

        resolver.openOutputStream(docUri)?.use { out ->
            sourceFile.inputStream().use { input -> input.copyTo(out) }
        } ?: error("Failed writing '$displayName' to selected folder")
    }

    private fun findChildDocument(treeUri: Uri, parentDocId: String, displayName: String): Uri? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri,
            parentDocId
        )
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME
        )
        return runCatching {
            activity.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    if (idIdx >= 0 && nameIdx >= 0 && cursor.getString(nameIdx) == displayName) {
                        return@use DocumentsContract.buildDocumentUriUsingTree(
                            treeUri,
                            cursor.getString(idIdx)
                        )
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun copyMediaFileToDir(mediaFile: LocalMediaFile, targetDir: File): File? {
        return runCatching {
            val uri = Uri.parse(mediaFile.uriOrPath)
            val safeName = mediaFile.name.replace(Regex("""[\\/*?:"<>|]"""), "_")
            val tempFile = File(targetDir, "input_$safeName")
            activity.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            } ?: error("Input stream null")
            tempFile
        }.getOrNull()
    }

    private fun queryDisplayName(uri: Uri): String? {
        activity.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                return cursor.getString(idx)
            }
        }
        return null
    }

    private fun guessMimeType(ext: String): String {
        val cleanExt = ext.lowercase()
        return when (cleanExt) {
            "mp3" -> "audio/mpeg"
            "mp4" -> "video/mp4"
            "wav" -> "audio/wav"
            "m4a" -> "audio/mp4"
            "webm" -> "video/webm"
            "mkv" -> "video/x-matroska"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(cleanExt) ?: "application/octet-stream"
        }
    }

    companion object {
        private const val MEDIA_STORE_DEFAULT_URI = "mediastore://downloads/FTDv2"
    }
}
