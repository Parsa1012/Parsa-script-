package com.example.model

import android.net.Uri

/**
 * Represents a single timed subtitle block in both source English and translated Persian.
 */
data class SubtitleCue(
    val index: Int,
    val startTimeMs: Long,
    val endTimeMs: Long,
    val englishText: String,
    val persianText: String
)

/**
 * Metadata extracted locally from the user-selected video Uri.
 */
data class VideoMetadata(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val mimeType: String
)

/**
 * Sequential workflow stages shown during cloud speech extraction, translation, and SRT creation.
 */
enum class ProcessingStage(val stepIndex: Int, val labelFa: String) {
    IDLE(0, "آماده شروع پردازش"),
    PREPARING_VIDEO(1, "آماده‌سازی و بررسی فایل ویدیو"),
    EXTRACTING_SPEECH(2, "استخراج گفتار انگلیسی و زمان‌بندی دقیق"),
    TRANSLATING_PERSIAN(3, "ترجمه روان و مناسب زیرنویس به فارسی"),
    BUILDING_SRT(4, "ساخت و قالب‌بندی فایل استاندارد SRT"),
    COMPLETED(5, "زیرنویس فارسی آماده ذخیره و اشتراک‌گذاری است")
}

enum class PreviewMode {
    CARDS,
    RAW_SRT
}

sealed interface ProcessingUiState {
    data object Idle : ProcessingUiState
    data class Processing(val stage: ProcessingStage) : ProcessingUiState
    data class Ready(
        val cues: List<SubtitleCue>,
        val rawSrt: String,
        val isSamplePlaceholder: Boolean
    ) : ProcessingUiState
    data class Error(val message: String) : ProcessingUiState
}

data class SubtitleStudioUiState(
    val selectedVideo: VideoMetadata? = null,
    val processingState: ProcessingUiState = ProcessingUiState.Idle,
    val previewMode: PreviewMode = PreviewMode.CARDS,
    val isSaving: Boolean = false,
    val lastSavedFileName: String? = null
)
