package com.ftd.downloader.domain.util

import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin Multiplatform port of URL extraction, playlist detection,
 * ANSI stripping, and filename sanitization from ftd_v2.py.
 */
object UrlUtils {
    private val ansiRegex = Regex("""\u001B\[[0-9;]*[a-zA-Z]""")
    private val unsafeFolderChars = Regex("""[\\/*?:"<>|]""")
    private val whitespaceOrComma = Regex("""[\s,]+""")
    private val listParamRegex = Regex("""[?&]list=([^&#]+)""")

    fun cleanAnsi(text: String): String = ansiRegex.replace(text, "").trim()

    fun cleanFileName(name: String): String {
        var clean = name
            .replace(Regex("""^%[0-9]*[a-zA-Z]?[_\s-]*"""), "")
            .replace(Regex("""%[0-9]*[a-zA-Z]"""), "")
            .replace(Regex("""^_+"""), "")
            .trim()
        return clean.ifEmpty { "media" }
    }

    fun sanitizeFolderName(name: String): String {
        val clean = unsafeFolderChars.replace(name, "_").trim()
        return clean.ifEmpty { "Playlist" }
    }

    fun isPlaylistUrl(url: String): Boolean {
        if (url.isBlank()) return false
        val lower = url.lowercase()
        return "/playlist" in lower ||
            "list=" in lower ||
            "/sets/" in lower ||
            "/album/" in lower
    }

    fun resolveCleanPlaylistUrl(url: String): String {
        if (url.isBlank()) return url
        val lower = url.lowercase()
        if ("list=" in lower && ("/watch" in lower || "youtu.be" in lower)) {
            val match = listParamRegex.find(url)
            val playlistId = match?.groupValues?.getOrNull(1)
            if (!playlistId.isNullOrBlank()) {
                return "https://www.youtube.com/playlist?list=$playlistId"
            }
        }
        return url
    }

    /**
     * Extract valid HTTP/HTTPS URLs from multi-line text or .txt file contents.
     * Ignores blank lines and # comments, splits on commas/whitespace, and deduplicates
     * while preserving insertion order.
     */
    fun extractUrls(rawText: String): List<String> {
        if (rawText.isBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        rawText.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            whitespaceOrComma.split(line).forEach { token ->
                val trimmed = token.trim()
                if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                    seen.add(trimmed)
                }
            }
        }
        return seen.toList()
    }

    fun parsePercentage(
        downloadedBytes: Long?,
        totalBytes: Long?,
        percentString: String?
    ): Float {
        if (totalBytes != null && downloadedBytes != null && totalBytes > 0L) {
            val pct = (downloadedBytes.toFloat() / totalBytes.toFloat()) * 100f
            return min(max(pct, 0f), 100f)
        }
        if (!percentString.isNullOrBlank()) {
            val cleaned = cleanAnsi(percentString).replace("%", "").trim()
            cleaned.toFloatOrNull()?.let { value ->
                return min(max(value, 0f), 100f)
            }
        }
        return 0f
    }
}
