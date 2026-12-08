package com.example.data.ai

import com.example.model.AiSettingsState
import com.example.model.AiTaskType
import com.example.model.ApiKeyEntry
import com.example.model.ApiKeyStatus
import com.example.model.FailoverTrace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class GeminiCallOutput(
    val text: String,
    val trace: FailoverTrace
)

data class KeyOutcomeUpdate(
    val keyId: String,
    val status: ApiKeyStatus,
    val message: String,
    val isSuccess: Boolean,
    val cooldownMs: Long = 0L
)

/**
 * Direct Google Gemini REST client featuring automatic multi-key rotation,
 * 60-second smart cooldown skipping for rate-limited (429) keys, and
 * prioritized multi-model failover per task.
 */
class GeminiDirectClient {

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    suspend fun generateWithFailover(
        task: AiTaskType,
        settings: AiSettingsState,
        requestBodyJson: JSONObject,
        onKeyOutcome: suspend (KeyOutcomeUpdate) -> Unit
    ): Result<GeminiCallOutput> = withContext(Dispatchers.IO) {
        val activeKeys = settings.apiKeys.filter { it.enabled && it.key.isNotBlank() }
        if (activeKeys.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException(
                    "هیچ کلید API فعالی ثبت نشده است. از بخش تنظیمات (آیکون چرخ‌دنده) کلید Google AI خود را اضافه کنید."
                )
            )
        }

        val models = settings.modelsByTask[task]
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.ifEmpty { task.defaultModels }
            ?: task.defaultModels

        val modelsToTry = if (settings.autoFailoverEnabled) models else models.take(1)
        val keysToTry = if (settings.autoFailoverEnabled) {
            orderKeysWithCooldown(activeKeys)
        } else {
            activeKeys.take(1)
        }

        val payloadString = requestBodyJson.toString()
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val switchEvents = mutableListOf<String>()
        var lastErrorMsg = "خطای نامشخص"

        for ((modelIndex, modelName) in modelsToTry.withIndex()) {
            var modelNotFound = false

            for ((keyIndex, keyEntry) in keysToTry.withIndex()) {
                coroutineContext.ensureActive()

                val url =
                    "https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent"
                val request = Request.Builder()
                    .url(url)
                    .addHeader("x-goog-api-key", keyEntry.key.trim())
                    .addHeader("Content-Type", "application/json; charset=utf-8")
                    .post(payloadString.toRequestBody(mediaType))
                    .build()

                try {
                    httpClient.newCall(request).execute().use { response ->
                        val responseBody = response.body?.string().orEmpty()
                        if (response.isSuccessful) {
                            val extractedText = extractCandidateText(responseBody)
                            if (extractedText.isNotBlank()) {
                                onKeyOutcome(
                                    KeyOutcomeUpdate(
                                        keyId = keyEntry.id,
                                        status = ApiKeyStatus.ACTIVE,
                                        message = "موفق ($modelName)",
                                        isSuccess = true
                                    )
                                )
                                val switchNote = switchEvents.lastOrNull()
                                return@withContext Result.success(
                                    GeminiCallOutput(
                                        text = extractedText,
                                        trace = FailoverTrace(
                                            modelUsed = modelName,
                                            keyLabel = keyEntry.label,
                                            switchedInfo = switchNote
                                        )
                                    )
                                )
                            } else {
                                lastErrorMsg = "پاسخ خالی از مدل $modelName"
                                onKeyOutcome(
                                    KeyOutcomeUpdate(
                                        keyId = keyEntry.id,
                                        status = ApiKeyStatus.ERROR,
                                        message = lastErrorMsg,
                                        isSuccess = false
                                    )
                                )
                                switchEvents.add("$modelName / ${keyEntry.label}: پاسخ خالی")
                            }
                        } else {
                            val apiError = parseApiErrorMessage(responseBody, response.code)
                            lastErrorMsg = "[$modelName | ${keyEntry.label}] HTTP ${response.code}: $apiError"

                            when (response.code) {
                                429 -> {
                                    onKeyOutcome(
                                        KeyOutcomeUpdate(
                                            keyId = keyEntry.id,
                                            status = ApiKeyStatus.RATE_LIMITED,
                                            message = "خنک‌سازی ۶۰ ثانیه‌ای (429)",
                                            isSuccess = false,
                                            cooldownMs = RATE_LIMIT_COOLDOWN_MS
                                        )
                                    )
                                    switchEvents.add("${keyEntry.label} به محدودیت 429 خورد (استراحت ۶۰ث)")
                                }
                                401, 403 -> {
                                    onKeyOutcome(
                                        KeyOutcomeUpdate(
                                            keyId = keyEntry.id,
                                            status = ApiKeyStatus.UNAUTHORIZED,
                                            message = "کلید نامعتبر (${response.code})",
                                            isSuccess = false
                                        )
                                    )
                                    switchEvents.add("${keyEntry.label} نامعتبر بود (${response.code})")
                                }
                                404 -> {
                                    modelNotFound = true
                                    switchEvents.add("مدل $modelName در دسترس نبود؛ سوییچ به اولویت بعدی")
                                }
                                else -> {
                                    if (response.code == 400 &&
                                        (apiError.contains("model", ignoreCase = true) ||
                                            apiError.contains("not found", ignoreCase = true) ||
                                            apiError.contains("not supported", ignoreCase = true))
                                    ) {
                                        modelNotFound = true
                                        switchEvents.add("مدل $modelName پشتیبانی نشد؛ سوییچ به اولویت بعدی")
                                    } else {
                                        onKeyOutcome(
                                            KeyOutcomeUpdate(
                                                keyId = keyEntry.id,
                                                status = ApiKeyStatus.ERROR,
                                                message = "خطای ${response.code}",
                                                isSuccess = false
                                            )
                                        )
                                        switchEvents.add("${keyEntry.label}: خطای ${response.code}")
                                    }
                                }
                            }
                        }
                    }
                } catch (e: IOException) {
                    lastErrorMsg =
                        "[$modelName | ${keyEntry.label}] خطای شبکه: ${e.localizedMessage ?: "Timeout"}"
                    onKeyOutcome(
                        KeyOutcomeUpdate(
                            keyId = keyEntry.id,
                            status = ApiKeyStatus.ERROR,
                            message = "خطای شبکه",
                            isSuccess = false
                        )
                    )
                    switchEvents.add("${keyEntry.label}: خطای شبکه")
                }

                if (modelNotFound) break
                if (keyIndex < keysToTry.lastIndex) continue
            }

            if (modelIndex < modelsToTry.lastIndex) {
                switchEvents.add("همه کلیدها برای $modelName ناموفق بودند -> مدل اولویت بعد")
            }
        }

        Result.failure(
            IllegalStateException(
                "تلاش با تمام مدل‌ها و کلیدهای فعال ناموفق بود.\nآخرین خطا: $lastErrorMsg"
            )
        )
    }

    private fun extractCandidateText(responseJson: String): String {
        return try {
            val root = JSONObject(responseJson)
            val candidates = root.optJSONArray("candidates") ?: return ""
            if (candidates.length() == 0) return ""
            val content = candidates.getJSONObject(0).optJSONObject("content") ?: return ""
            val parts = content.optJSONArray("parts") ?: return ""
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                if (!part.optBoolean("thought", false)) {
                    val text = part.optString("text", "")
                    if (text.isNotEmpty()) sb.append(text)
                }
            }
            sb.toString().trim()
        } catch (_: Exception) {
            ""
        }
    }

    private fun parseApiErrorMessage(responseJson: String, code: Int): String {
        return try {
            val root = JSONObject(responseJson)
            root.optJSONObject("error")?.optString("message").orEmpty().ifBlank { "HTTP $code" }
        } catch (_: Exception) {
            "HTTP $code"
        }
    }

    companion object {
        const val RATE_LIMIT_COOLDOWN_MS = 60_000L

        /**
         * Places keys NOT in rate-limit cooldown first; keeps cooled-down keys at the tail
         * (sorted by earliest cooldown expiry) so a single-key user isn't permanently blocked.
         */
        fun orderKeysWithCooldown(
            keys: List<ApiKeyEntry>,
            nowMs: Long = System.currentTimeMillis()
        ): List<ApiKeyEntry> {
            val readyKeys = keys.filter { !it.isInCooldown(nowMs) }
            val cooledDownKeys = keys
                .filter { it.isInCooldown(nowMs) }
                .sortedBy { it.cooldownUntilEpochMs }
            return readyKeys + cooledDownKeys
        }
    }
}
