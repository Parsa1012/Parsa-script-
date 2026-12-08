package com.example.data.srt

import com.example.model.SubtitleCue
import com.example.model.SubtitleExportFormat
import java.util.Locale

/**
 * Formats subtitle cues into standard SubRip (.srt) or WebVTT (.vtt) text,
 * and provides time-shift and cue editing helpers.
 */
object SrtFormatter {

    fun formatTimestamp(timeMs: Long, useDotMillis: Boolean = false): String {
        val safeMs = timeMs.coerceAtLeast(0L)
        val hours = safeMs / 3_600_000L
        val minutes = (safeMs % 3_600_000L) / 60_000L
        val seconds = (safeMs % 60_000L) / 1_000L
        val millis = safeMs % 1_000L
        val sep = if (useDotMillis) '.' else ','
        return String.format(Locale.US, "%02d:%02d:%02d%c%03d", hours, minutes, seconds, sep, millis)
    }

    fun formatCues(
        cues: List<SubtitleCue>,
        exportFormat: SubtitleExportFormat = SubtitleExportFormat.SRT_PERSIAN
    ): String {
        val validCues = cues.filter { it.persianText.isNotBlank() || it.englishText.isNotBlank() }
        if (validCues.isEmpty()) return ""

        val useVtt = exportFormat == SubtitleExportFormat.VTT_PERSIAN
        val builder = StringBuilder()
        if (useVtt) {
            builder.append("WEBVTT\n\n")
        }

        validCues.forEachIndexed { idx, cue ->
            val seq = idx + 1
            val start = cue.startTimeMs.coerceAtLeast(0L)
            val end = cue.endTimeMs.coerceAtLeast(start + 500L)

            val faText = cleanLines(cue.persianText)
            val enText = cleanLines(cue.englishText)
            val bodyText = when (exportFormat) {
                SubtitleExportFormat.SRT_PERSIAN, SubtitleExportFormat.VTT_PERSIAN -> {
                    faText.ifBlank { enText }
                }
                SubtitleExportFormat.SRT_BILINGUAL -> {
                    listOf(faText, enText).filter { it.isNotBlank() }.joinToString("\n")
                }
            }

            if (!useVtt) {
                builder.append(seq).append('\n')
            }
            builder.append(formatTimestamp(start, useDotMillis = useVtt))
                .append(" --> ")
                .append(formatTimestamp(end, useDotMillis = useVtt))
                .append('\n')
            builder.append(bodyText).append('\n')
            if (idx < validCues.lastIndex) {
                builder.append('\n')
            }
        }
        return builder.toString()
    }

    /**
     * Backward-compatible default SRT formatter.
     */
    fun formatCuesToSrt(cues: List<SubtitleCue>): String =
        formatCues(cues, SubtitleExportFormat.SRT_PERSIAN)

    fun shiftCues(cues: List<SubtitleCue>, deltaMs: Long): List<SubtitleCue> {
        return cues.mapIndexed { idx, cue ->
            val duration = (cue.endTimeMs - cue.startTimeMs).coerceAtLeast(500L)
            val newStart = (cue.startTimeMs + deltaMs).coerceAtLeast(0L)
            val shiftedEnd = (cue.endTimeMs + deltaMs).coerceAtLeast(newStart + duration)
            cue.copy(
                index = idx + 1,
                startTimeMs = newStart,
                endTimeMs = shiftedEnd
            )
        }
    }

    fun shiftSingleCue(
        cues: List<SubtitleCue>,
        cueIndex: Int,
        startDeltaMs: Long,
        endDeltaMs: Long
    ): List<SubtitleCue> {
        val updated = cues.map { cue ->
            if (cue.index != cueIndex) {
                cue
            } else {
                val newStart = (cue.startTimeMs + startDeltaMs).coerceAtLeast(0L)
                val newEnd = (cue.endTimeMs + endDeltaMs).coerceAtLeast(newStart + 400L)
                cue.copy(startTimeMs = newStart, endTimeMs = newEnd)
            }
        }
        return updated
            .sortedBy { it.startTimeMs }
            .mapIndexed { idx, cue -> cue.copy(index = idx + 1) }
    }

    fun computeAlignDeltaMs(cue: SubtitleCue, targetPlaybackMs: Long): Long {
        return targetPlaybackMs.coerceAtLeast(0L) - cue.startTimeMs
    }

    fun formatOffsetReadable(offsetMs: Long): String {
        if (offsetMs == 0L) return "۰ ثانیه"
        val sign = if (offsetMs > 0L) "+" else "-"
        val absSec = kotlin.math.abs(offsetMs) / 1000.0
        return String.format(Locale.US, "%s%.1f ثانیه", sign, absSec)
    }

    fun deleteCueAndReindex(cues: List<SubtitleCue>, cueIndex: Int): List<SubtitleCue> {
        return cues
            .filterNot { it.index == cueIndex }
            .mapIndexed { idx, cue -> cue.copy(index = idx + 1) }
    }

    fun mergeCueWithNext(cues: List<SubtitleCue>, cueIndex: Int): List<SubtitleCue> {
        val pos = cues.indexOfFirst { it.index == cueIndex }
        if (pos < 0 || pos >= cues.lastIndex) return cues

        val current = cues[pos]
        val next = cues[pos + 1]
        val mergedCue = SubtitleCue(
            index = current.index,
            startTimeMs = minOf(current.startTimeMs, next.startTimeMs),
            endTimeMs = maxOf(current.endTimeMs, next.endTimeMs),
            englishText = listOf(current.englishText, next.englishText)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString(" "),
            persianText = listOf(current.persianText, next.persianText)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
        )

        val result = cues.toMutableList()
        result[pos] = mergedCue
        result.removeAt(pos + 1)
        return result.mapIndexed { idx, cue -> cue.copy(index = idx + 1) }
    }

    fun suggestSubtitleFileName(
        videoDisplayName: String,
        exportFormat: SubtitleExportFormat = SubtitleExportFormat.SRT_PERSIAN
    ): String {
        val base = videoDisplayName
            .substringBeforeLast('.')
            .trim()
            .replace(Regex("[\\\\/:*?\"<>|]+"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
            .ifBlank { "persian_subtitles" }
        return "$base.${exportFormat.extension}"
    }

    fun suggestSrtFileName(videoDisplayName: String): String =
        suggestSubtitleFileName(videoDisplayName, SubtitleExportFormat.SRT_PERSIAN)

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

    private fun cleanLines(text: String): String =
        text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
}
