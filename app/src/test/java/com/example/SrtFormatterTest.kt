package com.example

import com.example.data.srt.SrtFormatter
import com.example.model.SubtitleCue
import org.junit.Assert.assertEquals
import org.junit.Test

class SrtFormatterTest {

    @Test
    fun formatTimestamp_formatsHoursMinutesSecondsMillisWithAsciiDigits() {
        assertEquals("00:00:00,000", SrtFormatter.formatTimestamp(0L))
        assertEquals("00:01:05,250", SrtFormatter.formatTimestamp(65_250L))
        assertEquals("01:02:03,009", SrtFormatter.formatTimestamp(3_723_009L))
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
    fun suggestSrtFileName_replacesVideoExtensionAndSanitizes() {
        assertEquals("lecture_01.fa.srt", SrtFormatter.suggestSrtFileName("lecture_01.mp4"))
        assertEquals("my_video.fa.srt", SrtFormatter.suggestSrtFileName("my:video?.mkv"))
    }
}
