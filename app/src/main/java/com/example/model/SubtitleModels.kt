package com.example.model

import android.net.Uri

data class SubtitleCue(
    val index: Int,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val englishText: String,
    val persianText: String
)

data class VideoMetadata(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val mimeType: String
)

enum class ProcessingStage(val stepIndex: Int, val labelFa: String) {
    IDLE(0, "آماده شروع پردازش"),
    PREPARING_VIDEO(1, "آماده‌سازی و بررسی فایل ویدیو"),
    EXTRACTING_SPEECH(2, "استخراج گفتار انگلیسی و زمان‌بندی دقیق"),
    TRANSLATING_PERSIAN(3, "ترجمه روان و مناسب زیرنویس"),
    BUILDING_SRT(4, "ساخت و قالب‌بندی فایل استاندارد زیرنویس"),
    COMPLETED(5, "زیرنویس آماده ذخیره و اشتراک‌گذاری است")
}

enum class PreviewMode {
    CARDS,
    RAW_SRT
}

enum class SubtitleExportFormat(
    val labelFa: String,
    val extension: String,
    val mimeType: String
) {
    SRT_PERSIAN("SRT فارسی", "fa.srt", "application/x-subrip"),
    SRT_BILINGUAL("SRT دوزبانه", "bilingual.srt", "application/x-subrip"),
    VTT_PERSIAN("WebVTT", "fa.vtt", "text/vtt")
}

enum class AiTaskType(
    val titleFa: String,
    val descriptionFa: String,
    val defaultModels: List<String>
) {
    TRANSCRIBE(
        titleFa = "مدل‌های استخراج گفتار و زیرنویس (Transcribe)",
        descriptionFa = "برای تبدیل گفتار انگلیسی به متن زمان‌بندی‌شده حین تماشا یا ساخت SRT",
        defaultModels = listOf("gemini-3.5-transcribe", "gemini-3.5-flash")
    ),
    LIVE_DUB(
        titleFa = "مدل‌های دوبله زنده (Live Translate)",
        descriptionFa = "برای دوبله تکه به تکه هم‌زمان با پخش ویدیو",
        defaultModels = listOf("gemini-4-live-translate", "gemini-3.5-flash")
    ),
    SUBTITLE_TRANSLATE(
        titleFa = "مدل‌های ترجمه روان و اصطلاحی زیرنویس",
        descriptionFa = "برای ترجمه متن‌های استخراج‌شده به فارسی عامیانه و زبان‌های دیگر",
        defaultModels = listOf("gemini-3.5-flash", "gemini-4-hydrogen")
    )
}

enum class ApiKeyStatus(val labelFa: String) {
    READY("آماده"),
    ACTIVE("فعال"),
    RATE_LIMITED("محدودیت نرخ (429)"),
    UNAUTHORIZED("نامعتبر / رد شده"),
    ERROR("خطای موقت")
}

data class ApiKeyEntry(
    val id: String,
    val label: String,
    val key: String,
    val enabled: Boolean = true,
    val lastStatus: ApiKeyStatus = ApiKeyStatus.READY,
    val lastStatusMessage: String = "",
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val cooldownUntilEpochMs: Long = 0L
) {
    fun isInCooldown(nowMs: Long = System.currentTimeMillis()): Boolean =
        cooldownUntilEpochMs > nowMs

    fun remainingCooldownSeconds(nowMs: Long = System.currentTimeMillis()): Int =
        ((cooldownUntilEpochMs - nowMs).coerceAtLeast(0L) / 1000L).toInt()
}

data class AiSettingsState(
    val apiKeys: List<ApiKeyEntry> = emptyList(),
    val modelsByTask: Map<AiTaskType, List<String>> = AiTaskType.entries.associateWith { it.defaultModels },
    val autoFailoverEnabled: Boolean = true,
    val targetLanguage: String = "فارسی عامیانه (روان با اصطلاحات ایرانی)",
    val chunkDurationSec: Int = 60,
    val subtitleFontSizeSp: Float = 15f,
    val showBilingualOverlay: Boolean = true,
    val dubSpeechRate: Float = 1.08f,
    val dubOriginalVolumeDuck: Float = 0.12f
)

enum class LiveWatchMode(val labelFa: String) {
    NORMAL("پخش عادی"),
    LIVE_TRANSCRIBE("زیرنویس هم‌زمان (Transcribe)"),
    LIVE_DUB("دوبله زنده تکه به تکه (Live Translate)")
}

data class FailoverTrace(
    val modelUsed: String,
    val keyLabel: String,
    val switchedInfo: String? = null
)

sealed interface ProcessingUiState {
    data object Idle : ProcessingUiState
    data class Processing(val stage: ProcessingStage) : ProcessingUiState
    data class Ready(
        val cues: List<SubtitleCue>,
        val rawSrt: String
    ) : ProcessingUiState
    data class Error(val message: String) : ProcessingUiState
}

data class SubtitleStudioUiState(
    val selectedVideo: VideoMetadata? = null,
    val processingState: ProcessingUiState = ProcessingUiState.Idle,
    val batchProgressText: String? = null,
    val previewMode: PreviewMode = PreviewMode.CARDS,
    val exportFormat: SubtitleExportFormat = SubtitleExportFormat.SRT_PERSIAN,
    val subtitleSearchQuery: String = "",
    val totalTimeShiftMs: Long = 0L,
    val currentPlaybackMs: Long = 0L,
    val isSaving: Boolean = false,
    val lastSavedFileName: String? = null,
    val liveWatchMode: LiveWatchMode = LiveWatchMode.NORMAL,
    val isChunkBuffering: Boolean = false,
    val bufferingMessage: String? = null,
    val activeCueIndex: Int? = null,
    val activeSubtitleText: String? = null,
    val activeEnglishText: String? = null,
    val bufferedChunkIndices: Set<Int> = emptySet(),
    val liveCues: List<SubtitleCue> = emptyList(),
    val isTranslatingCues: Boolean = false,
    val isTestingConnection: Boolean = false,
    val connectionTestResult: String? = null,
    val lastFailoverTrace: FailoverTrace? = null,
    val showSettingsDialog: Boolean = false,
    val aiSettings: AiSettingsState = AiSettingsState()
)
