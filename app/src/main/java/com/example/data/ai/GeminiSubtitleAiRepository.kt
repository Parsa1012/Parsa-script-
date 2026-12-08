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
 * batched colloquial subtitle translation, and connection testing via GeminiDirectClient.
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

        // Batch cues into chunks of 35 so long videos never hit output token truncation.
        val batches = cues.chunked(TRANSLATION_BATCH_SIZE)
        val updatedAll = mutableListOf<SubtitleCue>()
        var lastTrace: FailoverTrace? = null

        for (batch in batches) {
            val previousContext = updatedAll.takeLast(3)
            val batchResult = translateBatch(
                batch = batch,
                previousContext = previousContext,
                targetLanguage = targetLanguage,
                settings = settings,
                onKeyOutcome = onKeyOutcome
            ).getOrElse { return Result.failure(it) }

            updatedAll.addAll(batchResult.cues)
            lastTrace = batchResult.trace
        }

        return Result.success(
            TranslationAiResult(
                cues = updatedAll,
                trace = lastTrace ?: FailoverTrace(modelUsed = "", keyLabel = "")
            )
        )
    }

    private suspend fun translateBatch(
        batch: List<SubtitleCue>,
        previousContext: List<SubtitleCue>,
        targetLanguage: String,
        settings: AiSettingsState,
        onKeyOutcome: suspend (KeyOutcomeUpdate) -> Unit
    ): Result<TranslationAiResult> {
        val inputLines = JSONArray().apply {
            batch.forEach { cue ->
                put(
                    JSONObject().apply {
                        put("index", cue.index)
                        put("englishText", cue.englishText.ifBlank { cue.persianText })
                    }
                )
            }
        }

        val contextBlock = buildPrecedingContextPrompt(previousContext)
        val prompt = """
            You are an expert film subtitle translator.
            Translate the following English dialogue lines into "$targetLanguage".
            Style guidelines:
            - Make the translation completely natural, fluent, colloquial, and situation-aware — NOT stiff, literal, or robotic.
            - Keep continuity across consecutive lines (pronouns, character tone, formal vs informal).
            - If translating to Persian, use authentic everyday Persian/Iranian conversational phrasing and idioms that fit the scene's emotion and context, while keeping each subtitle short and easy to read on screen.
            - Preserve every "index" accurately.
            $contextBlock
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
                    put("maxOutputTokens", 8192)
                }
            )
        }

        return client.generateWithFailover(
            task = AiTaskType.SUBTITLE_TRANSLATE,
            settings = settings,
            requestBodyJson = requestJson,
            onKeyOutcome = onKeyOutcome
        ).mapCatching { output ->
            val translatedByIndex = parseTranslationMap(output.text)
            val updated = batch.map { cue ->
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
                    put("maxOutputTokens", 8192)
                }
            )
        }
    }

    companion object {
        private const val TRANSLATION_BATCH_SIZE = 35

        fun extractJsonPayload(raw: String): String {
            val trimmed = raw.trim()
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()

            val objStart = trimmed.indexOf('{')
            val arrStart = trimmed.indexOf('[')
            val start = when {
                objStart >= 0 && arrStart >= 0 -> minOf(objStart, arrStart)
                objStart >= 0 -> objStart
                arrStart >= 0 -> arrStart
                else -> return trimmed
            }
            val openChar = trimmed[start]
            val closeChar = if (openChar == '{') '}' else ']'
            val end = trimmed.lastIndexOf(closeChar)
            return if (end > start) trimmed.substring(start, end + 1) else trimmed.substring(start)
        }

        fun parseChunkCues(
            rawText: String,
            chunkStartMs: Long,
            chunkDurationMs: Long,
            isDubMode: Boolean
        ): List<SubtitleCue> {
            val cleanJson = extractJsonPayload(rawText)
            val arr: JSONArray = if (cleanJson.startsWith("[")) {
                JSONArray(cleanJson)
            } else {
                val root = JSONObject(cleanJson)
                root.optJSONArray("cues") ?: return emptyList()
            }

            val result = mutableListOf<SubtitleCue>()
            val targetField = if (isDubMode) "spokenDubText" else "translatedText"

            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val rawStart = obj.optLong("startOffsetMs", 0L).coerceIn(0L, chunkDurationMs)
                val rawEnd = obj.optLong("endOffsetMs", (rawStart + 2_000L))
                    .coerceIn(rawStart + 400L, chunkDurationMs + 500L)
                val english = obj.optString("englishText", "").trim()
                val translated = obj.optString(targetField, "").trim()
                    .ifBlank { obj.optString("translatedText", "").trim() }
                    .ifBlank { obj.optString("spokenDubText", "").trim() }
                    .ifBlank { english }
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

        fun parseTranslationMap(rawText: String): Map<Int, String> {
            val cleanJson = extractJsonPayload(rawText)
            val arr: JSONArray = if (cleanJson.startsWith("[")) {
                JSONArray(cleanJson)
            } else {
                val root = JSONObject(cleanJson)
                root.optJSONArray("translations") ?: return emptyMap()
            }
            val map = mutableMapOf<Int, String>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val idx = item.optInt("index", -1)
                val text = item.optString("translatedText", "").trim()
                if (idx >= 0 && text.isNotBlank()) {
                    map[idx] = text
                }
            }
            return map
        }
    }
}
