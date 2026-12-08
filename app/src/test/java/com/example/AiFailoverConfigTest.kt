package com.example

import com.example.data.settings.AiSettingsStore
import com.example.model.AiSettingsState
import com.example.model.AiTaskType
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
    }

    @Test
    fun maskKey_neverExposesMiddleCharacters() {
        val masked = AiSettingsStore.maskKey("AIzaSyDemoSecretKey12345")
        assertTrue(masked.startsWith("AIza"))
        assertTrue(masked.endsWith("2345"))
        assertTrue(masked.contains("••••••"))
        assertEquals("••••", AiSettingsStore.maskKey("short"))
    }
}
