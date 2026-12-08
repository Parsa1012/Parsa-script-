package com.example

import com.example.data.srt.SrtFormatter
import com.example.model.SubtitleCue
import com.example.model.SubtitleExportFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SrtFormatterTest {

    @Test
    fun formatTimestamp_formatsHoursMinutesSecondsMillisWithAsciiDigits() {
        assertEquals("00:00:00,000", SrtFormatter.formatTimestamp(0L))
        assertEquals("00:01:05,250", SrtFormatter.formatTimestamp(65_250L))
        assertEquals("01:02:03,009", SrtFormatter.formatTimestamp(3_723_009L))
        assertEquals("00:01:05.250", SrtFormatter.formatTimestamp(65_250L, useDotMillis = true))
    }

    @Test
    fun formatCuesToSrt_producesStandardSrtWithSequentialIndicesAndBlankLines() {
        val cues = listOf(
            SubtitleCue(
                index = 4,
                startTimeMs = 500L,
                endTimeMs = 3_200L,
                englishText = "Hello everyone.",
                persianText = "سلام به همه."
            ),
            SubtitleCue(
                index = 9,
                startTimeMs = 3_500L,
                endTimeMs = 7_125L,
                englishText = "Welcome back.",
                persianText = "خوش برگشتید."
            )
        )

        val expected = """
            1
            00:00:00,500 --> 00:00:03,200
            سلام به همه.

            2
            00:00:03,500 --> 00:00:07,125
            خوش برگشتید.
            
        """.trimIndent()

        assertEquals(expected, SrtFormatter.formatCuesToSrt(cues))
    }

    @Test
    fun formatCues_supportsBilingualSrtAndWebVtt() {
        val cues = listOf(
            SubtitleCue(
                index = 1,
                startTimeMs = 1_000L,
                endTimeMs = 4_000L,
                englishText = "Good morning.",
                persianText = "صبح بخیر."
            )
        )

        val bilingual = SrtFormatter.formatCues(cues, SubtitleExportFormat.SRT_BILINGUAL)
        assertTrue(bilingual.contains("صبح بخیر.\nGood morning."))

        val vtt = SrtFormatter.formatCues(cues, SubtitleExportFormat.VTT_PERSIAN)
        assertTrue(vtt.startsWith("WEBVTT\n\n"))
        assertTrue(vtt.contains("00:00:01.000 --> 00:00:04.000"))
    }

    @Test
    fun shiftCues_clampsAtZeroAndShiftsForward() {
        val cues = listOf(
            SubtitleCue(index = 1, startTimeMs = 300L, endTimeMs = 1_500L, englishText = "Hi", persianText = "سلام"),
            SubtitleCue(index = 2, startTimeMs = 2_000L, endTimeMs = 3_500L, englishText = "Bye", persianText = "خداحافظ")
        )

        val shiftedBack = SrtFormatter.shiftCues(cues, -500L)
        assertEquals(0L, shiftedBack[0].startTimeMs)
        assertEquals(1_200L, shiftedBack[0].endTimeMs)
        assertEquals(1_500L, shiftedBack[1].startTimeMs)

        val shiftedForward = SrtFormatter.shiftCues(cues, 500L)
        assertEquals(800L, shiftedForward[0].startTimeMs)
        assertEquals(2_000L, shiftedForward[0].endTimeMs)
    }

    @Test
    fun deleteAndMergeCues_reindexesSequentially() {
        val cues = listOf(
            SubtitleCue(index = 1, startTimeMs = 0L, endTimeMs = 1_500L, englishText = "First", persianText = "اول"),
            SubtitleCue(index = 2, startTimeMs = 1_600L, endTimeMs = 3_000L, englishText = "Second", persianText = "دوم"),
            SubtitleCue(index = 3, startTimeMs = 3_100L, endTimeMs = 4_500L, englishText = "Third", persianText = "سوم")
        )

        val merged = SrtFormatter.mergeCueWithNext(cues, 1)
        assertEquals(2, merged.size)
        assertEquals(0L, merged[0].startTimeMs)
        assertEquals(3_000L, merged[0].endTimeMs)
        assertEquals("First Second", merged[0].englishText)
        assertEquals("اول\nدوم", merged[0].persianText)
        assertEquals(2, merged[1].index)

        val deleted = SrtFormatter.deleteCueAndReindex(merged, 1)
        assertEquals(1, deleted.size)
        assertEquals(1, deleted[0].index)
        assertEquals("Third", deleted[0].englishText)
    }

    @Test
    fun shiftCues_preservesDurationWhenClampedAtZero() {
        val cues = listOf(
            SubtitleCue(index = 1, startTimeMs = 200L, endTimeMs = 1_200L, englishText = "A", persianText = "الف")
        )
        val shifted = SrtFormatter.shiftCues(cues, -1_000L)
        assertEquals(0L, shifted[0].startTimeMs)
        assertEquals(1_000L, shifted[0].endTimeMs)
    }

    @Test
    fun shiftSingleCue_adjustsOnlyTargetCueAndMaintainsMinDuration() {
        val cues = listOf(
            SubtitleCue(index = 1, startTimeMs = 1_000L, endTimeMs = 2_500L, englishText = "One", persianText = "یک"),
            SubtitleCue(index = 2, startTimeMs = 3_000L, endTimeMs = 5_000L, englishText = "Two", persianText = "دو")
        )

        val shiftedCue2 = SrtFormatter.shiftSingleCue(cues, cueIndex = 2, startDeltaMs = -500L, endDeltaMs = -500L)
        assertEquals(1_000L, shiftedCue2[0].startTimeMs)
        assertEquals(2_500L, shiftedCue2[0].endTimeMs)
        assertEquals(2_500L, shiftedCue2[1].startTimeMs)
        assertEquals(4_500L, shiftedCue2[1].endTimeMs)

        // Ensure end cannot cross below start + 400ms
        val clampedEnd = SrtFormatter.shiftSingleCue(cues, cueIndex = 1, startDeltaMs = 0L, endDeltaMs = -5_000L)
        assertEquals(1_000L, clampedEnd[0].startTimeMs)
        assertEquals(1_400L, clampedEnd[0].endTimeMs)
    }

    @Test
    fun computeAlignDeltaMs_and_formatOffsetReadable_workAccurately() {
        val cue = SubtitleCue(index = 1, startTimeMs = 4_200L, endTimeMs = 6_000L, englishText = "Hi", persianText = "سلام")
        assertEquals(1_800L, SrtFormatter.computeAlignDeltaMs(cue, targetPlaybackMs = 6_000L))
        assertEquals(-1_200L, SrtFormatter.computeAlignDeltaMs(cue, targetPlaybackMs = 3_000L))

        assertEquals("۰ ثانیه", SrtFormatter.formatOffsetReadable(0L))
        assertEquals("+1.5 ثانیه", SrtFormatter.formatOffsetReadable(1_500L))
        assertEquals("-2.0 ثانیه", SrtFormatter.formatOffsetReadable(-2_000L))
    }

    @Test
    fun suggestSrtFileName_replacesVideoExtensionAndSanitizes() {
        assertEquals("lecture_01.fa.srt", SrtFormatter.suggestSrtFileName("lecture_01.mp4"))
        assertEquals("my_video.fa.srt", SrtFormatter.suggestSrtFileName("my:video?.mkv"))
        assertEquals(
            "clip.fa.vtt",
            SrtFormatter.suggestSubtitleFileName("clip.mp4", SubtitleExportFormat.VTT_PERSIAN)
        )
    }
}
