package com.ftd.downloader.platform

import com.ftd.downloader.domain.model.LocalMediaFile
import com.ftd.downloader.domain.model.LocalTargetFormat
import com.ftd.downloader.domain.model.PlaylistPreviewInfo
import com.ftd.downloader.domain.model.ProgressSnapshot
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import platform.AVFoundation.AVAssetExportPresetAppleM4A
import platform.AVFoundation.AVAssetExportPresetHighestQuality
import platform.AVFoundation.AVAssetExportSession
import platform.AVFoundation.AVAssetExportSessionStatusCompleted
import platform.AVFoundation.AVFileTypeAppleM4A
import platform.AVFoundation.AVFileTypeMPEG4
import platform.AVFoundation.AVURLAsset
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSString
import platform.Foundation.NSURL
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDomainMask
import platform.Foundation.stringWithContentsOfURL
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskIdentifier
import platform.UIKit.UIBackgroundTaskInvalid
import platform.UIKit.UIDocumentPickerDelegateProtocol
import platform.UIKit.UIDocumentPickerViewController
import platform.UIKit.UIPasteboard
import platform.UIKit.UIViewController
import platform.UniformTypeIdentifiers.UTTypeAudio
import platform.UniformTypeIdentifiers.UTTypeFolder
import platform.UniformTypeIdentifiers.UTTypeMovie
import platform.UniformTypeIdentifiers.UTTypePlainText
import platform.darwin.NSObject
import kotlin.concurrent.Volatile

/**
 * Optional Swift/ObjC delegate that iOS host code can inject to connect
 * FFmpegKit-iOS or a companion yt-dlp service while sharing 100% of Compose UI.
 */
interface IosMediaEngineDelegate {
    fun isFfmpegAvailable(): Boolean
    suspend fun inspectPlaylist(url: String): Result<PlaylistPreviewInfo>
    suspend fun downloadItem(
        url: String,
        request: DownloadRequest,
        onStatus: (String) -> Unit,
        onProgress: (ProgressSnapshot) -> Unit
    ): Boolean
}

@OptIn(ExperimentalForeignApi::class)
class IosPlatformBridge(
    private val mediaDelegate: IosMediaEngineDelegate? = null
) : PlatformBridge {

    override val platformLabel: String = "Apple iOS"

    @Volatile
    private var cancelled = false

    private var activePickerDelegate: NSObject? = null

    override fun getDefaultDirectory(): PickedDirectory {
        val urls = NSFileManager.defaultManager.URLsForDirectory(
            directory = NSDocumentDirectory,
            inDomains = NSUserDomainMask
        )
        val docsUrl = (urls.firstOrNull() as? NSURL)
        val ftdUrl = docsUrl?.URLByAppendingPathComponent("FTDv2", isDirectory = true)
        if (ftdUrl != null) {
            NSFileManager.defaultManager.createDirectoryAtURL(
                url = ftdUrl,
                withIntermediateDirectories = true,
                attributes = null,
                error = null
            )
            val path = ftdUrl.path ?: "Documents/FTDv2"
            return PickedDirectory(displayPath = path, uriOrPath = path)
        }
        return PickedDirectory(displayPath = "Documents/FTDv2", uriOrPath = "Documents/FTDv2")
    }

    override suspend fun readClipboardText(): String? = withContext(Dispatchers.Main) {
        UIPasteboard.generalPasteboard.string
    }

    override suspend fun copyToClipboard(text: String): Boolean = withContext(Dispatchers.Main) {
        UIPasteboard.generalPasteboard.string = text
        true
    }

    override suspend fun pickTextFile(): PickedTextFile? = withContext(Dispatchers.Main) {
        val deferred = CompletableDeferred<PickedTextFile?>()
        val picker = UIDocumentPickerViewController(
            forOpeningContentTypes = listOf(UTTypePlainText),
            asCopy = true
        )
        picker.allowsMultipleSelection = false
        val delegate = object : NSObject(), UIDocumentPickerDelegateProtocol {
            override fun documentPicker(
                controller: UIDocumentPickerViewController,
                didPickDocumentsAtURLs: List<*>
            ) {
                val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL
                if (url == null) {
                    deferred.complete(null)
                    return
                }
                val name = url.lastPathComponent ?: "urls.txt"
                val content = NSString.stringWithContentsOfURL(
                    url = url,
                    encoding = NSUTF8StringEncoding,
                    error = null
                ) ?: ""
                deferred.complete(PickedTextFile(fileName = name, content = content))
                activePickerDelegate = null
            }

            override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
                deferred.complete(null)
                activePickerDelegate = null
            }
        }
        activePickerDelegate = delegate
        picker.delegate = delegate
        topViewController()?.presentViewController(picker, animated = true, completion = null)
            ?: deferred.complete(null)
        deferred.await()
    }

    override suspend fun pickMediaFiles(): List<LocalMediaFile> = withContext(Dispatchers.Main) {
        val deferred = CompletableDeferred<List<LocalMediaFile>>()
        val picker = UIDocumentPickerViewController(
            forOpeningContentTypes = listOf(UTTypeMovie, UTTypeAudio),
            asCopy = true
        )
        picker.allowsMultipleSelection = true
        val delegate = object : NSObject(), UIDocumentPickerDelegateProtocol {
            override fun documentPicker(
                controller: UIDocumentPickerViewController,
                didPickDocumentsAtURLs: List<*>
            ) {
                val files = didPickDocumentsAtURLs.mapNotNull { entry ->
                    val url = entry as? NSURL ?: return@mapNotNull null
                    val path = url.path ?: return@mapNotNull null
                    LocalMediaFile(
                        id = NSUUID().UUIDString,
                        name = url.lastPathComponent ?: "media_file",
                        uriOrPath = path
                    )
                }
                deferred.complete(files)
                activePickerDelegate = null
            }

            override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
                deferred.complete(emptyList())
                activePickerDelegate = null
            }
        }
        activePickerDelegate = delegate
        picker.delegate = delegate
        topViewController()?.presentViewController(picker, animated = true, completion = null)
            ?: deferred.complete(emptyList())
        deferred.await()
    }

    override suspend fun pickOutputDirectory(): PickedDirectory? = withContext(Dispatchers.Main) {
        val deferred = CompletableDeferred<PickedDirectory?>()
        val picker = UIDocumentPickerViewController(
            forOpeningContentTypes = listOf(UTTypeFolder)
        )
        picker.allowsMultipleSelection = false
        val delegate = object : NSObject(), UIDocumentPickerDelegateProtocol {
            override fun documentPicker(
                controller: UIDocumentPickerViewController,
                didPickDocumentsAtURLs: List<*>
            ) {
                val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL
                val path = url?.path
                if (path != null) {
                    deferred.complete(
                        PickedDirectory(
                            displayPath = url.lastPathComponent ?: path,
                            uriOrPath = path
                        )
                    )
                } else {
                    deferred.complete(null)
                }
                activePickerDelegate = null
            }

            override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
                deferred.complete(null)
                activePickerDelegate = null
            }
        }
        activePickerDelegate = delegate
        picker.delegate = delegate
        topViewController()?.presentViewController(picker, animated = true, completion = null)
            ?: deferred.complete(null)
        deferred.await()
    }

    override fun openOutputDirectory(uriOrPath: String): Boolean {
        val url = NSURL.URLWithString("shareddocuments://$uriOrPath") ?: return false
        return if (UIApplication.sharedApplication.canOpenURL(url)) {
            UIApplication.sharedApplication.openURL(url)
            true
        } else {
            false
        }
    }

    override fun isFfmpegAvailable(): Boolean = mediaDelegate?.isFfmpegAvailable() ?: true

    override suspend fun inspectPlaylist(url: String): Result<PlaylistPreviewInfo> {
        mediaDelegate?.let { return it.inspectPlaylist(url) }
        return Result.failure(
            IllegalStateException("Connect an IosMediaEngineDelegate (yt-dlp / server companion) in ContentView.swift to inspect remote URLs on iOS.")
        )
    }

    override suspend fun executeUrlDownloads(
        request: DownloadRequest,
        onStatus: (String) -> Unit,
        onProgress: (ProgressSnapshot) -> Unit
    ): BatchExecutionResult {
        cancelled = false
        val delegate = mediaDelegate
        if (delegate == null) {
            onStatus("iOS media delegate not configured. Add yt-dlp/FFmpegKit bridge in Swift.")
            return BatchExecutionResult(succeeded = 0, failed = request.urls.size, cancelled = false)
        }
        var bgTaskId: UIBackgroundTaskIdentifier = UIBackgroundTaskInvalid
        bgTaskId = UIApplication.sharedApplication.beginBackgroundTaskWithName("FTDv2Download") {
            cancelled = true
            if (bgTaskId != UIBackgroundTaskInvalid) {
                UIApplication.sharedApplication.endBackgroundTask(bgTaskId)
                bgTaskId = UIBackgroundTaskInvalid
            }
        }
        return try {
            var ok = 0
            var err = 0
            val total = request.urls.size
            for ((idx, url) in request.urls.withIndex()) {
                if (cancelled) break
                onProgress(
                    ProgressSnapshot(
                        batchFraction = idx.toFloat() / total.toFloat(),
                        batchLabel = "Queue Progress: Item ${idx + 1} of $total"
                    )
                )
                val success = delegate.downloadItem(url, request, onStatus, onProgress)
                if (success) ok++ else err++
            }
            BatchExecutionResult(succeeded = ok, failed = err, cancelled = cancelled)
        } finally {
            if (bgTaskId != UIBackgroundTaskInvalid) {
                UIApplication.sharedApplication.endBackgroundTask(bgTaskId)
            }
        }
    }

    override suspend fun executeLocalConversions(
        request: LocalConvertRequest,
        onStatus: (String) -> Unit,
        onProgress: (Float) -> Unit
    ): BatchExecutionResult = withContext(Dispatchers.IO) {
        cancelled = false
        var bgTaskId: UIBackgroundTaskIdentifier = UIBackgroundTaskInvalid
        bgTaskId = UIApplication.sharedApplication.beginBackgroundTaskWithName("FTDv2Convert") {
            cancelled = true
            if (bgTaskId != UIBackgroundTaskInvalid) {
                UIApplication.sharedApplication.endBackgroundTask(bgTaskId)
                bgTaskId = UIBackgroundTaskInvalid
            }
        }
        try {
            var succeeded = 0
            var failed = 0
            val total = request.files.size

            for ((index, mediaFile) in request.files.withIndex()) {
                if (cancelled) break
                onProgress(index.toFloat() / total.toFloat())
                onStatus("[${index + 1}/$total] Exporting ${mediaFile.name}...")

                val inputUrl = NSURL.fileURLWithPath(mediaFile.uriOrPath)
                val baseName = mediaFile.name.substringBeforeLast(".")
                val targetExt = if (request.targetFormat == LocalTargetFormat.MP4) "mp4" else "m4a"
                val outPath = "${request.outputDirUri}/$baseName.$targetExt"
                val outputUrl = NSURL.fileURLWithPath(outPath)

                val preset = when (request.targetFormat) {
                    LocalTargetFormat.MP4 -> AVAssetExportPresetHighestQuality
                    LocalTargetFormat.MP3, LocalTargetFormat.WAV -> AVAssetExportPresetAppleM4A
                }

                val asset = AVURLAsset.assetWithURL(inputUrl)
                val session = AVAssetExportSession(asset = asset, presetName = preset)
                if (session == null) {
                    failed++
                    continue
                }

                val exported = CompletableDeferred<Boolean>()
                session.outputURL = outputUrl
                session.outputFileType = if (request.targetFormat == LocalTargetFormat.MP4) {
                    AVFileTypeMPEG4
                } else {
                    AVFileTypeAppleM4A
                }
                session.exportAsynchronouslyWithCompletionHandler {
                    exported.complete(session.status == AVAssetExportSessionStatusCompleted)
                }

                if (exported.await()) succeeded++ else failed++
            }

            BatchExecutionResult(
                succeeded = succeeded,
                failed = failed,
                cancelled = cancelled
            )
        } finally {
            if (bgTaskId != UIBackgroundTaskInvalid) {
                UIApplication.sharedApplication.endBackgroundTask(bgTaskId)
            }
        }
    }

    override fun requestCancel() {
        cancelled = true
    }

    private fun topViewController(): UIViewController? {
        return UIApplication.sharedApplication.keyWindow?.rootViewController
    }
}
