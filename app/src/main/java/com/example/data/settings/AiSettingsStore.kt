package com.example.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AiSettingsState
import com.example.model.AiTaskType
import com.example.model.ApiKeyEntry
import com.example.model.ApiKeyStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.aiSettingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "zirnevis_ai_settings"
)

class AiSettingsStore(private val context: Context) {

    private object Keys {
        val API_KEYS_JSON = stringPreferencesKey("api_keys_json")
        val MODELS_JSON = stringPreferencesKey("models_by_task_json")
        val AUTO_FAILOVER = booleanPreferencesKey("auto_failover")
        val TARGET_LANGUAGE = stringPreferencesKey("target_language")
        val CHUNK_DURATION_SEC = intPreferencesKey("chunk_duration_sec_v2")
        val SUBTITLE_FONT_SIZE_SP = floatPreferencesKey("subtitle_font_size_sp")
        val SHOW_BILINGUAL_OVERLAY = booleanPreferencesKey("show_bilingual_overlay")
        val DUB_SPEECH_RATE = floatPreferencesKey("dub_speech_rate")
        val DUB_ORIGINAL_VOLUME_DUCK = floatPreferencesKey("dub_original_volume_duck")
    }

    val settingsFlow: Flow<AiSettingsState> = context.aiSettingsDataStore.data.map { prefs ->
        val keys = parseApiKeys(prefs[Keys.API_KEYS_JSON])
        val models = parseModelsMap(prefs[Keys.MODELS_JSON])
        val autoFailover = prefs[Keys.AUTO_FAILOVER] ?: true
        val targetLang = prefs[Keys.TARGET_LANGUAGE]
            ?: "فارسی عامیانه (روان با اصطلاحات ایرانی)"
        val chunkDuration = (prefs[Keys.CHUNK_DURATION_SEC] ?: 60).coerceIn(15, 120)
        val fontSize = (prefs[Keys.SUBTITLE_FONT_SIZE_SP] ?: 15f).coerceIn(12f, 24f)
        val showBilingual = prefs[Keys.SHOW_BILINGUAL_OVERLAY] ?: true
        val speechRate = (prefs[Keys.DUB_SPEECH_RATE] ?: 1.08f).coerceIn(0.8f, 1.5f)
        val duckVolume = (prefs[Keys.DUB_ORIGINAL_VOLUME_DUCK] ?: 0.12f).coerceIn(0f, 0.5f)

        AiSettingsState(
            apiKeys = keys,
            modelsByTask = models,
            autoFailoverEnabled = autoFailover,
            targetLanguage = targetLang,
            chunkDurationSec = chunkDuration,
            subtitleFontSizeSp = fontSize,
            showBilingualOverlay = showBilingual,
            dubSpeechRate = speechRate,
            dubOriginalVolumeDuck = duckVolume
        )
    }

    suspend fun addApiKey(label: String, rawKey: String) {
        val cleanKey = rawKey.trim()
        if (cleanKey.isEmpty()) return
        context.aiSettingsDataStore.edit { prefs ->
            val current = parseApiKeys(prefs[Keys.API_KEYS_JSON]).toMutableList()
            val cleanLabel = label.trim().ifEmpty { "کلید ${current.size + 1}" }
            current.add(
                ApiKeyEntry(
                    id = UUID.randomUUID().toString(),
                    label = cleanLabel,
                    key = cleanKey,
                    enabled = true
                )
            )
            prefs[Keys.API_KEYS_JSON] = serializeApiKeys(current)
        }
    }

    suspend fun removeApiKey(id: String) {
        context.aiSettingsDataStore.edit { prefs ->
            val current = parseApiKeys(prefs[Keys.API_KEYS_JSON]).filterNot { it.id == id }
            prefs[Keys.API_KEYS_JSON] = serializeApiKeys(current)
        }
    }

    suspend fun toggleApiKey(id: String, enabled: Boolean) {
        context.aiSettingsDataStore.edit { prefs ->
            val updated = parseApiKeys(prefs[Keys.API_KEYS_JSON]).map {
                if (it.id == id) it.copy(enabled = enabled) else it
            }
            prefs[Keys.API_KEYS_JSON] = serializeApiKeys(updated)
        }
    }

    suspend fun moveApiKey(id: String, direction: Int) {
        context.aiSettingsDataStore.edit { prefs ->
            val list = parseApiKeys(prefs[Keys.API_KEYS_JSON]).toMutableList()
            val index = list.indexOfFirst { it.id == id }
            val target = index + direction
            if (index >= 0 && target in list.indices) {
                val item = list.removeAt(index)
                list.add(target, item)
                prefs[Keys.API_KEYS_JSON] = serializeApiKeys(list)
            }
        }
    }

    suspend fun recordKeyOutcome(
        id: String,
        status: ApiKeyStatus,
        message: String,
        isSuccess: Boolean,
        cooldownMs: Long = 0L
    ) {
        val now = System.currentTimeMillis()
        context.aiSettingsDataStore.edit { prefs ->
            val updated = parseApiKeys(prefs[Keys.API_KEYS_JSON]).map { entry ->
                if (entry.id == id) {
                    entry.copy(
                        lastStatus = status,
                        lastStatusMessage = message,
                        successCount = if (isSuccess) entry.successCount + 1 else entry.successCount,
                        failureCount = if (!isSuccess) entry.failureCount + 1 else entry.failureCount,
                        cooldownUntilEpochMs = if (isSuccess) {
                            0L
                        } else if (cooldownMs > 0L) {
                            now + cooldownMs
                        } else {
                            entry.cooldownUntilEpochMs
                        }
                    )
                } else {
                    entry
                }
            }
            prefs[Keys.API_KEYS_JSON] = serializeApiKeys(updated)
        }
    }

    suspend fun resetAllKeyCooldowns() {
        context.aiSettingsDataStore.edit { prefs ->
            val updated = parseApiKeys(prefs[Keys.API_KEYS_JSON]).map {
                it.copy(
                    lastStatus = ApiKeyStatus.READY,
                    lastStatusMessage = "",
                    cooldownUntilEpochMs = 0L
                )
            }
            prefs[Keys.API_KEYS_JSON] = serializeApiKeys(updated)
        }
    }

    suspend fun setModelsForTask(task: AiTaskType, models: List<String>) {
        val sanitized = models.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val finalModels = sanitized.ifEmpty { task.defaultModels }
        context.aiSettingsDataStore.edit { prefs ->
            val currentMap = parseModelsMap(prefs[Keys.MODELS_JSON]).toMutableMap()
            currentMap[task] = finalModels
            prefs[Keys.MODELS_JSON] = serializeModelsMap(currentMap)
        }
    }

    suspend fun setAutoFailover(enabled: Boolean) {
        context.aiSettingsDataStore.edit { prefs ->
            prefs[Keys.AUTO_FAILOVER] = enabled
        }
    }

    suspend fun setTargetLanguage(language: String) {
        val clean = language.trim().ifEmpty { "فارسی عامیانه (روان با اصطلاحات ایرانی)" }
        context.aiSettingsDataStore.edit { prefs ->
            prefs[Keys.TARGET_LANGUAGE] = clean
        }
    }

    suspend fun setChunkDurationSec(seconds: Int) {
        context.aiSettingsDataStore.edit { prefs ->
            prefs[Keys.CHUNK_DURATION_SEC] = seconds.coerceIn(15, 120)
        }
    }

    suspend fun setSubtitleAppearance(fontSizeSp: Float, showBilingual: Boolean) {
        context.aiSettingsDataStore.edit { prefs ->
            prefs[Keys.SUBTITLE_FONT_SIZE_SP] = fontSizeSp.coerceIn(12f, 24f)
            prefs[Keys.SHOW_BILINGUAL_OVERLAY] = showBilingual
        }
    }

    suspend fun setDubbingAudioSettings(speechRate: Float, originalVolumeDuck: Float) {
        context.aiSettingsDataStore.edit { prefs ->
            prefs[Keys.DUB_SPEECH_RATE] = speechRate.coerceIn(0.8f, 1.5f)
            prefs[Keys.DUB_ORIGINAL_VOLUME_DUCK] = originalVolumeDuck.coerceIn(0f, 0.5f)
        }
    }

    private fun parseApiKeys(json: String?): List<ApiKeyEntry> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { idx ->
                val obj = array.optJSONObject(idx) ?: return@mapNotNull null
                val keyVal = obj.optString("key", "")
                if (keyVal.isBlank()) return@mapNotNull null
                val statusName = obj.optString("lastStatus", ApiKeyStatus.READY.name)
                val status = runCatching { ApiKeyStatus.valueOf(statusName) }
                    .getOrDefault(ApiKeyStatus.READY)
                ApiKeyEntry(
                    id = obj.optString("id", UUID.randomUUID().toString()),
                    label = obj.optString("label", "کلید ${idx + 1}"),
                    key = keyVal,
                    enabled = obj.optBoolean("enabled", true),
                    lastStatus = status,
                    lastStatusMessage = obj.optString("lastStatusMessage", ""),
                    successCount = obj.optInt("successCount", 0),
                    failureCount = obj.optInt("failureCount", 0),
                    cooldownUntilEpochMs = obj.optLong("cooldownUntilEpochMs", 0L)
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun serializeApiKeys(keys: List<ApiKeyEntry>): String {
        val array = JSONArray()
        keys.forEach { entry ->
            array.put(
                JSONObject().apply {
                    put("id", entry.id)
                    put("label", entry.label)
                    put("key", entry.key)
                    put("enabled", entry.enabled)
                    put("lastStatus", entry.lastStatus.name)
                    put("lastStatusMessage", entry.lastStatusMessage)
                    put("successCount", entry.successCount)
                    put("failureCount", entry.failureCount)
                    put("cooldownUntilEpochMs", entry.cooldownUntilEpochMs)
                }
            )
        }
        return array.toString()
    }

    private fun parseModelsMap(json: String?): Map<AiTaskType, List<String>> {
        val defaults = AiTaskType.entries.associateWith { it.defaultModels }.toMutableMap()
        if (json.isNullOrBlank()) return defaults
        return try {
            val obj = JSONObject(json)
            AiTaskType.entries.forEach { task ->
                val arr = obj.optJSONArray(task.name)
                if (arr != null && arr.length() > 0) {
                    val list = (0 until arr.length())
                        .map { arr.optString(it).trim() }
                        .filter { it.isNotEmpty() }
                    if (list.isNotEmpty()) {
                        defaults[task] = list
                    }
                }
            }
            defaults
        } catch (_: Exception) {
            defaults
        }
    }

    private fun serializeModelsMap(map: Map<AiTaskType, List<String>>): String {
        val obj = JSONObject()
        map.forEach { (task, models) ->
            val arr = JSONArray()
            models.forEach { arr.put(it) }
            obj.put(task.name, arr)
        }
        return obj.toString()
    }

    companion object {
        fun maskKey(key: String): String {
            val trimmed = key.trim()
            if (trimmed.length <= 8) return "••••"
            return "${trimmed.take(4)}••••••${trimmed.takeLast(4)}"
        }
    }
}
