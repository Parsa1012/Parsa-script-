package com.example.data.srt

import com.example.model.SubtitleCue
import java.util.Locale

/**
 * Formats subtitle cues into standard SubRip (.srt) text.
 */
object SrtFormatter {

    /**
     * Formats milliseconds into strict SRT timestamp: HH:MM:SS,mmm (always ASCII digits).
     */
    fun formatTimestamp(timeMs: Long): String {
        val safeMs = timeMs.coerceAtLeast(0L)
        val hours = safeMs / 3_600_000L
        val minutes = (safeMs % 3_600_000L) / 60_000L
        val seconds = (safeMs % 60_000L) / 1_000L
        val millis = safeMs % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    }

    /**
     * Converts a list of cues into a compliant SRT document:
     * - 1-based sequential numbering
     * - HH:MM:SS,mmm --> HH:MM:SS,mmm
     * - Clean Persian subtitle text
     * - Blank line separating each block
     */
    fun formatCuesToSrt(cues: List<SubtitleCue>): String {
        val validCues = cues.filter { it.persianText.isNotBlank() }
        if (validCues.isEmpty()) return ""

        val builder = StringBuilder()
        validCues.forEachIndexed { idx, cue ->
            val seq = idx + 1
            val start = cue.startTimeMs.coerceAtLeast(0L)
            val end = cue.endTimeMs.coerceAtLeast(start + 500L)
            val cleanedText = cue.persianText
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")

            builder.append(seq).append('\n')
            builder.append(formatTimestamp(start))
                .append(" --> ")
                .append(formatTimestamp(end))
                .append('\n')
            builder.append(cleanedText).append('\n')
            if (idx < validCues.lastIndex) {
                builder.append('\n')
            }
        }
        return builder.toString()
    }

    /**
     * Builds a safe .srt file name derived from the selected video's display name.
     */
    fun suggestSrtFileName(videoDisplayName: String): String {
        val base = videoDisplayName
            .substringBeforeLast('.')
            .trim()
            .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
            .ifBlank { "persian_subtitles" }
        return "$base.fa.srt"
    }

    /**
     * Formats duration in milliseconds to human-readable MM:SS or HH:MM:SS.
     */
    fun formatDurationReadable(durationMs: Long): String {
        if (durationMs <= 0L) return "نامشخص"
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
