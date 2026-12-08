package com.example.data.ai

import android.util.Base64
import com.example.data.media.AudioChunkPayload
import com.example.model.AiSettingsState
import com.example.model.AiTaskType
import com.example.model.FailoverTrace
import com.example.model.SubtitleCue
import org.json.JSONArray
import org.json.JSONObject

data class ChunkAiResult(
    val cues: List<SubtitleCue>,
    val trace: FailoverTrace
)

data class TranslationAiResult(
    val cues: List<SubtitleCue>,
    val trace: FailoverTrace
)

/**
 * Orchestrates context-aware audio chunk transcription, live chunk dubbing translation,
 * colloquial subtitle translation, and connection testing via GeminiDirectClient.
 */
class GeminiSubtitleAiRepository(
    private val client: GeminiDirectClient = GeminiDirectClient()
) {

    suspend fun transcribeAudioChunk(
        chunk: AudioChunkPayload,
        targetLanguage: String,
        settings: AiSettingsState,
        previousCuesContext: List<SubtitleCue> = emptyList(),
        onKeyOutcome: suspend (KeyOutcomeUpdate) -> Unit
    ): Result<ChunkAiResult> {
        val chunkDurationMs = (chunk.endMs - chunk.startMs).coerceAtLeast(1_000L)
        val contextBlock = buildPrecedingContextPrompt(previousCuesContext)
        val prompt = """
            Listen carefully to this audio clip (duration: ${chunkDurationMs}ms).
            Transcribe every spoken English phrase with accurate millisecond timestamps relative to the start of THIS clip (0 to $chunkDurationMs).
            Also provide a concise, natural subtitle translation in "$targetLanguage" suitable for displaying on screen while watching.
            Keep tone, pronouns, formality, and terminology consistent with any preceding dialogue context below.
            $contextBlock
            If there is only music or silence, return an empty cues array.
            Return strict JSON only.
        """.trimIndent()

        val schema = JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put(
                        "cues",
                        JSONObject().apply {
                            put("type", "ARRAY")
                            put(
                                "items",
                                JSONObject().apply {
                                    put("type", "OBJECT")
                                    put(
                                        "properties",
                                        JSONObject().apply {
                                            put("startOffsetMs", JSONObject().put("type", "INTEGER"))
                                            put("endOffsetMs", JSONObject().put("type", "INTEGER"))
                                            put("englishText", JSONObject().put("type", "STRING"))
                                            put("translatedText", JSONObject().put("type", "STRING"))
                                        }
                                    )
                                    put(
                                        "required",
                                        JSONArray(
                                            listOf(
                                                "startOffsetMs",
                                                "endOffsetMs",
                                                "englishText",
                                                "translatedText"
                                            )
                                        )
                                    )
                                }
                            )
                        }
                    )
                }
            )
            put("required", JSONArray(listOf("cues")))
        }

        val requestJson = buildAudioJsonRequest(
            audioBytes = chunk.bytes,
            mimeType = chunk.mimeType,
            prompt = prompt,
            schema = schema
        )

        return client.generateWithFailover(
            task = AiTaskType.TRANSCRIBE,
            settings = settings,
            requestBodyJson = requestJson,
            onKeyOutcome = onKeyOutcome
        ).mapCatching { output ->
            val cues = parseChunkCues(output.text, chunk.startMs, chunkDurationMs, isDubMode = false)
            ChunkAiResult(cues = cues, trace = output.trace)
        }
    }

    suspend fun liveDubAudioChunk(
        chunk: AudioChunkPayload,
        targetLanguage: String,
        settings: AiSettingsState,
        previousCuesContext: List<SubtitleCue> = emptyList(),
        onKeyOutcome: suspend (KeyOutcomeUpdate) -> Unit
    ): Result<ChunkAiResult> {
        val chunkDurationMs = (chunk.endMs - chunk.startMs).coerceAtLeast(1_000L)
        val contextBlock = buildPrecedingContextPrompt(previousCuesContext)
        val prompt = """
            You are a real-time movie voice dubbing translator.
            Listen to this ${chunkDurationMs}ms audio segment.
            Extract spoken English lines with start/end millisecond offsets (0 to $chunkDurationMs) and translate each line into natural, fast-to-speak, colloquial dubbing speech in "$targetLanguage" (matching tone, emotion, pronouns, and timing so it can be spoken aloud in sync with the scene).
            $contextBlock
            If there is no speech in this segment, return an empty cues array.
            Return strict JSON only.
        """.trimIndent()

        val schema = JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put(
                        "cues",
                        JSONObject().apply {
                            put("type", "ARRAY")
                            put(
                                "items",
                                JSONObject().apply {
                                    put("type", "OBJECT")
                                    put(
                                        "properties",
                                        JSONObject().apply {
                                            put("startOffsetMs", JSONObject().put("type", "INTEGER"))
                                            put("endOffsetMs", JSONObject().put("type", "INTEGER"))
                                            put("englishText", JSONObject().put("type", "STRING"))
                                            put("spokenDubText", JSONObject().put("type", "STRING"))
                                        }
                                    )
                                    put(
                                        "required",
                                        JSONArray(
                                            listOf(
                                                "startOffsetMs",
                                                "endOffsetMs",
                                                "englishText",
                                                "spokenDubText"
                                            )
                                        )
                                    )
                                }
                            )
                        }
                    )
                }
            )
            put("required", JSONArray(listOf("cues")))
        }

        val requestJson = buildAudioJsonRequest(
            audioBytes = chunk.bytes,
            mimeType = chunk.mimeType,
            prompt = prompt,
            schema = schema
        )

        return client.generateWithFailover(
            task = AiTaskType.LIVE_DUB,
            settings = settings,
            requestBodyJson = requestJson,
            onKeyOutcome = onKeyOutcome
        ).mapCatching { output ->
            val cues = parseChunkCues(output.text, chunk.startMs, chunkDurationMs, isDubMode = true)
            ChunkAiResult(cues = cues, trace = output.trace)
        }
    }

    suspend fun translateCuesColloquial(
        cues: List<SubtitleCue>,
        targetLanguage: String,
        settings: AiSettingsState,
        onKeyOutcome: suspend (KeyOutcomeUpdate) -> Unit
    ): Result<TranslationAiResult> {
        if (cues.isEmpty()) {
            return Result.failure(
                IllegalStateException("ابتدا باید بخشی از ویدیو ترنسکرایب شود تا متن انگلیسی برای ترجمه وجود داشته باشد.")
            )
        }

        val inputLines = JSONArray().apply {
            cues.forEach { cue ->
                put(
                    JSONObject().apply {
                        put("index", cue.index)
                        put("englishText", cue.englishText.ifBlank { cue.persianText })
                    }
                )
            }
        }

        val prompt = """
            You are an expert film subtitle translator.
            Translate the following English dialogue lines into "$targetLanguage".
            Style guidelines:
            - Make the translation completely natural, fluent, colloquial, and situation-aware — NOT stiff, literal, or robotic.
            - Keep continuity across consecutive lines (pronouns, character tone, formal vs informal).
            - If translating to Persian, use authentic everyday Persian/Iranian conversational phrasing and idioms that fit the scene's emotion and context, while keeping each subtitle short and easy to read on screen.
            - Preserve every "index" accurately.
            Input lines JSON:
            $inputLines
        """.trimIndent()

        val schema = JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put(
                        "translations",
                        JSONObject().apply {
                            put("type", "ARRAY")
                            put(
                                "items",
                                JSONObject().apply {
                                    put("type", "OBJECT")
                                    put(
                                        "properties",
                                        JSONObject().apply {
                                            put("index", JSONObject().put("type", "INTEGER"))
                                            put("translatedText", JSONObject().put("type", "STRING"))
                                        }
                                    )
                                    put("required", JSONArray(listOf("index", "translatedText")))
                                }
                            )
                        }
                    )
                }
            )
            put("required", JSONArray(listOf("translations")))
        }

        val requestJson = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", prompt))
                        )
                    }
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("responseMimeType", "application/json")
                    put("responseSchema", schema)
                    put("maxOutputTokens", 4096)
                }
            )
        }

        return client.generateWithFailover(
            task = AiTaskType.SUBTITLE_TRANSLATE,
            settings = settings,
            requestBodyJson = requestJson,
            onKeyOutcome = onKeyOutcome
        ).mapCatching { output ->
            val cleanJson = stripPossibleFences(output.text)
            val root = JSONObject(cleanJson)
            val arr = root.getJSONArray("translations")
            val translatedByIndex = mutableMapOf<Int, String>()
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                translatedByIndex[item.getInt("index")] = item.getString("translatedText").trim()
            }
            val updated = cues.map { cue ->
                val newText = translatedByIndex[cue.index]
                if (!newText.isNullOrBlank()) cue.copy(persianText = newText) else cue
            }
            TranslationAiResult(cues = updated, trace = output.trace)
        }
    }

    suspend fun testConnection(
        settings: AiSettingsState,
        onKeyOutcome: suspend (KeyOutcomeUpdate) -> Unit
    ): Result<FailoverTrace> {
        val requestJson = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", "Reply with only: OK"))
                        )
                    }
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("maxOutputTokens", 16)
                }
            )
        }
        return client.generateWithFailover(
            task = AiTaskType.SUBTITLE_TRANSLATE,
            settings = settings,
            requestBodyJson = requestJson,
            onKeyOutcome = onKeyOutcome
        ).map { it.trace }
    }

    private fun buildPrecedingContextPrompt(previousCues: List<SubtitleCue>): String {
        if (previousCues.isEmpty()) return ""
        val lines = previousCues.takeLast(3).joinToString("\n") { cue ->
            "- [EN]: ${cue.englishText} => [Translated]: ${cue.persianText}"
        }
        return """
            Preceding dialogue context from the previous seconds (DO NOT re-include these in your output; use only for tone/pronoun continuity):
            $lines
        """.trimIndent()
    }

    private fun buildAudioJsonRequest(
        audioBytes: ByteArray,
        mimeType: String,
        prompt: String,
        schema: JSONObject
    ): JSONObject {
        val base64Audio = Base64.encodeToString(audioBytes, Base64.NO_WRAP)
        return JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put(
                            "parts",
                            JSONArray().apply {
                                put(
                                    JSONObject().put(
                                        "inlineData",
                                        JSONObject().apply {
                                            put("mimeType", mimeType)
                                            put("data", base64Audio)
                                        }
                                    )
                                )
                                put(JSONObject().put("text", prompt))
                            }
                        )
                    }
                )
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("responseMimeType", "application/json")
                    put("responseSchema", schema)
                    put("maxOutputTokens", 4096)
                }
            )
        }
    }

    private fun parseChunkCues(
        rawText: String,
        chunkStartMs: Long,
        chunkDurationMs: Long,
        isDubMode: Boolean
    ): List<SubtitleCue> {
        val cleanJson = stripPossibleFences(rawText)
        val root = JSONObject(cleanJson)
        val arr = root.optJSONArray("cues") ?: return emptyList()
        val result = mutableListOf<SubtitleCue>()
        val targetField = if (isDubMode) "spokenDubText" else "translatedText"

        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val rawStart = obj.optLong("startOffsetMs", 0L).coerceIn(0L, chunkDurationMs)
            val rawEnd = obj.optLong("endOffsetMs", (rawStart + 2_000L))
                .coerceIn(rawStart + 400L, chunkDurationMs + 500L)
            val english = obj.optString("englishText", "").trim()
            val translated = obj.optString(targetField, "").trim().ifBlank { english }
            if (english.isBlank() && translated.isBlank()) continue

            result.add(
                SubtitleCue(
                    index = i + 1,
                    startTimeMs = chunkStartMs + rawStart,
                    endTimeMs = chunkStartMs + rawEnd,
                    englishText = english,
                    persianText = translated
                )
            )
        }
        return result
    }

    private fun stripPossibleFences(raw: String): String {
        val trimmed = raw.trim()
        if (!trimmed.startsWith("```")) return trimmed
        return trimmed
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
    }
}
