package com.example

import com.example.data.ai.GeminiDirectClient
import com.example.data.ai.GeminiSubtitleAiRepository
import com.example.data.settings.AiSettingsStore
import com.example.model.AiSettingsState
import com.example.model.AiTaskType
import com.example.model.ApiKeyEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiFailoverConfigTest {

    @Test
    fun defaultModels_includeRequestedGeminiModelsInPriorityOrder() {
        val defaults = AiSettingsState().modelsByTask
        assertEquals(
            listOf("gemini-3.5-transcribe", "gemini-3.5-flash"),
            defaults[AiTaskType.TRANSCRIBE]
        )
        assertEquals(
            listOf("gemini-4-live-translate", "gemini-3.5-flash"),
            defaults[AiTaskType.LIVE_DUB]
        )
        assertEquals(
            listOf("gemini-3.5-flash", "gemini-4-hydrogen"),
            defaults[AiTaskType.SUBTITLE_TRANSLATE]
        )
        assertEquals(60, AiSettingsState().chunkDurationSec)
    }

    @Test
    fun maskKey_neverExposesMiddleCharacters() {
        val masked = AiSettingsStore.maskKey("AIzaSyDemoSecretKey12345")
        assertTrue(masked.startsWith("AIza"))
        assertTrue(masked.endsWith("2345"))
        assertTrue(masked.contains("••••••"))
        assertEquals("••••", AiSettingsStore.maskKey("short"))
    }

    @Test
    fun orderKeysWithCooldown_putsReadyKeysFirstAndSortsCooledDownByEarliestExpiry() {
        val now = 1_000_000L
        val keys = listOf(
            ApiKeyEntry(id = "k1", label = "Key 1", key = "a1", cooldownUntilEpochMs = now + 50_000L),
            ApiKeyEntry(id = "k2", label = "Key 2", key = "a2", cooldownUntilEpochMs = now + 10_000L),
            ApiKeyEntry(id = "k3", label = "Key 3", key = "a3", cooldownUntilEpochMs = 0L),
            ApiKeyEntry(id = "k4", label = "Key 4", key = "a4", cooldownUntilEpochMs = now - 1_000L)
        )

        val ordered = GeminiDirectClient.orderKeysWithCooldown(keys, now)
        assertEquals(listOf("k3", "k4", "k2", "k1"), ordered.map { it.id })
    }

    @Test
    fun extractJsonPayload_handlesMarkdownFencesAndPreambleProse() {
        val raw = """
            Here is the JSON result:
            ```json
            {
              "cues": [
                {
                  "startOffsetMs": 500,
                  "endOffsetMs": 2500,
                  "englishText": "What's up?",
                  "translatedText": "چه خبر؟"
                }
              ]
            }
            ```
            Done!
        """.trimIndent()

        val extracted = GeminiSubtitleAiRepository.extractJsonPayload(raw)
        assertTrue(extracted.startsWith("{"))
        assertTrue(extracted.endsWith("}"))
        assertTrue(extracted.contains("\"translatedText\": \"چه خبر؟\""))
    }

    @Test
    fun extractJsonPayload_handlesBareArrayWithSurroundingText() {
        val raw = "Result:\n[{\"index\": 1, \"translatedText\": \"دمت گرم!\"}]\nEnd."
        val extracted = GeminiSubtitleAiRepository.extractJsonPayload(raw)
        assertEquals("[{\"index\": 1, \"translatedText\": \"دمت گرم!\"}]", extracted)
    }
}
