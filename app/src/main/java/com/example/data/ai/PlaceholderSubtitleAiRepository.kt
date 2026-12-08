package com.example.data.ai

import com.example.model.ProcessingStage
import com.example.model.SubtitleCue
import com.example.model.VideoMetadata
import kotlinx.coroutines.delay

/**
 * Placeholder repository used when Firebase AI Logic is not enabled.
 * Produces clearly labeled sample Persian subtitle cues scaled to the selected video's duration
 * so the full SRT formatting, preview, editing, Downloads export, and Share workflows operate end-to-end.
 */
class PlaceholderSubtitleAiRepository : SubtitleAiRepository {

    override val isLiveCloudEnabled: Boolean = false

    override suspend fun extractAndTranslate(
        video: VideoMetadata,
        onStageChanged: (ProcessingStage) -> Unit
    ): Result<List<SubtitleCue>> {
        if (video.displayName.isBlank()) {
            return Result.failure(IllegalArgumentException("فایل ویدیویی معتبر نیست."))
        }

        onStageChanged(ProcessingStage.PREPARING_VIDEO)
        delay(550L)

        onStageChanged(ProcessingStage.EXTRACTING_SPEECH)
        delay(750L)

        onStageChanged(ProcessingStage.TRANSLATING_PERSIAN)
        delay(750L)

        val sampleDialogues = listOf(
            "Welcome to today's walkthrough of the project." to
                "[نمونه] به مرور بخش‌های اصلی این پروژه خوش آمدید.",
            "First, let's check how audio tracks align with the timeline." to
                "[نمونه] ابتدا هم‌زمانی گفتار انگلیسی با زمان‌بندی دقیق را بررسی می‌کنیم.",
            "Notice how each sentence stays brief and natural to read." to
                "[نمونه] هر جمله کوتاه و روان تنظیم شده تا روی صفحه راحت خوانده شود.",
            "You can edit any Persian line directly before saving the file." to
                "[نمونه] پیش از ذخیره نهایی، می‌توانید هر خط فارسی را ویرایش کنید.",
            "Enable Firebase AI Logic to transcribe and translate real video audio." to
                "[نمونه] برای پردازش واقعی صدای ویدیو، اتصال Firebase را فعال کنید."
        )

        val totalDurationMs = if (video.durationMs >= 5_000L) video.durationMs else 20_000L
        val leadInMs = 400L
        val usableDuration = (totalDurationMs - leadInMs * 2).coerceAtLeast(10_000L)
        val slotDuration = usableDuration / sampleDialogues.size
        val gapMs = 250L

        val cues = sampleDialogues.mapIndexed { index, (en, fa) ->
            val start = leadInMs + index * slotDuration
            val end = (start + slotDuration - gapMs).coerceAtLeast(start + 1_200L)
            SubtitleCue(
                index = index + 1,
                startTimeMs = start,
                endTimeMs = end,
                englishText = en,
                persianText = fa
            )
        }

        return Result.success(cues)
    }
}
