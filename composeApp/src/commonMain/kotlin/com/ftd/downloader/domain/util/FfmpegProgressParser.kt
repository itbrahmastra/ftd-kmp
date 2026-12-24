package com.ftd.downloader.domain.util

/**
 * Pure Kotlin Multiplatform parser for FFmpeg console output,
 * extracting total duration, elapsed time, conversion speed, ETA, and size.
 */
object FfmpegProgressParser {
    private val durationRegex = Regex("""Duration:\s*(\d{2}):(\d{2}):(\d{2}(?:\.\d+)?)""")
    private val timeRegex = Regex("""time=(\d{2}):(\d{2}):(\d{2}(?:\.\d+)?)""")
    private val speedRegex = Regex("""speed=\s*([\d.]+)x""")
    private val bitrateRegex = Regex("""bitrate=\s*([\d.]+\s*kbits/s)""")
    private val sizeRegex = Regex("""size=\s*(\d+\s*kB)""")

    data class FfmpegProgress(
        val fraction: Float,
        val percentage: Int,
        val currentTimeText: String,
        val totalDurationText: String,
        val speedText: String,
        val etaText: String,
        val sizeText: String,
        val summaryText: String
    )

    fun parseDurationSeconds(line: String): Double? {
        val match = durationRegex.find(line) ?: return null
        val hours = match.groupValues[1].toDoubleOrNull() ?: 0.0
        val minutes = match.groupValues[2].toDoubleOrNull() ?: 0.0
        val seconds = match.groupValues[3].toDoubleOrNull() ?: 0.0
        return hours * 3600.0 + minutes * 60.0 + seconds
    }

    fun parseTimeSeconds(line: String): Double? {
        val match = timeRegex.find(line) ?: return null
        val hours = match.groupValues[1].toDoubleOrNull() ?: 0.0
        val minutes = match.groupValues[2].toDoubleOrNull() ?: 0.0
        val seconds = match.groupValues[3].toDoubleOrNull() ?: 0.0
        return hours * 3600.0 + minutes * 60.0 + seconds
    }

    fun parseSpeed(line: String): String? {
        return speedRegex.find(line)?.groupValues?.get(1)?.let { "${it}x" }
    }

    fun parseBitrate(line: String): String? {
        return bitrateRegex.find(line)?.groupValues?.get(1)
    }

    fun parseSize(line: String): String? {
        return sizeRegex.find(line)?.groupValues?.get(1)
    }

    fun formatSeconds(sec: Double, forceHours: Boolean = false): String {
        val totalSec = sec.toLong().coerceAtLeast(0)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0 || forceHours) {
            "${pad2(h)}:${pad2(m)}:${pad2(s)}"
        } else {
            "${pad2(m)}:${pad2(s)}"
        }
    }

    private fun pad2(n: Long): String = if (n in 0..9) "0$n" else "$n"

    fun calculateProgress(
        currentLine: String,
        totalDurationSeconds: Double?
    ): FfmpegProgress? {
        val currentSec = parseTimeSeconds(currentLine) ?: return null
        val speed = parseSpeed(currentLine).orEmpty()
        val size = parseSize(currentLine).orEmpty()
        val totalDurationSec = totalDurationSeconds?.takeIf { it > 0.0 }
        val hasHours = (totalDurationSec ?: 0.0) >= 3600.0
        val currentFormatted = formatSeconds(currentSec, forceHours = hasHours)

        val fraction: Float
        val pct: Int
        val totalFormatted: String
        val eta: String

        if (totalDurationSec != null) {
            val rawFraction = (currentSec / totalDurationSec).toFloat()
            fraction = rawFraction.coerceIn(0f, 1f)
            pct = (fraction * 100).toInt()
            totalFormatted = formatSeconds(totalDurationSec, forceHours = hasHours)

            val speedMultiplier = speed.removeSuffix("x").toDoubleOrNull()
            eta = if (speedMultiplier != null && speedMultiplier > 0.0 && currentSec < totalDurationSec) {
                val remainingSeconds = (totalDurationSec - currentSec) / speedMultiplier
                formatSeconds(remainingSeconds, forceHours = false)
            } else ""
        } else {
            fraction = 0f
            pct = 0
            totalFormatted = ""
            eta = ""
        }

        val parts = mutableListOf<String>()
        if (pct > 0) {
            parts.add("$pct%")
        }
        if (totalFormatted.isNotEmpty()) {
            parts.add("($currentFormatted / $totalFormatted)")
        } else {
            parts.add(currentFormatted)
        }
        if (speed.isNotEmpty()) {
            parts.add(speed)
        }
        if (eta.isNotEmpty()) {
            parts.add("ETA $eta")
        }

        return FfmpegProgress(
            fraction = fraction,
            percentage = pct,
            currentTimeText = currentFormatted,
            totalDurationText = totalFormatted,
            speedText = speed,
            etaText = eta,
            sizeText = size,
            summaryText = "Converting: " + parts.joinToString(" · ")
        )
    }
}
