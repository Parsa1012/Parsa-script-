package com.example.data.ai

import com.example.model.ProcessingStage
import com.example.model.SubtitleCue
import com.example.model.VideoMetadata

/**
 * Abstraction for cloud-based English speech extraction with timestamps and Persian subtitle translation.
 */
interface SubtitleAiRepository {
    val isLiveCloudEnabled: Boolean

    suspend fun extractAndTranslate(
        video: VideoMetadata,
        onStageChanged: (ProcessingStage) -> Unit
    ): Result<List<SubtitleCue>>
}
