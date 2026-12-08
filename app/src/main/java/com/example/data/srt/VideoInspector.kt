package com.example.data.srt

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.VideoMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Inspects a selected video Uri locally using ContentResolver and MediaMetadataRetriever.
 */
object VideoInspector {

    suspend fun inspect(context: Context, uri: Uri): Result<VideoMetadata> =
        withContext(Dispatchers.IO) {
            try {
                val resolver = context.contentResolver
                val mimeType = resolver.getType(uri) ?: "video/mp4"

                var displayName = "video.mp4"
                var sizeBytes = 0L

                resolver.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (cursor.moveToFirst()) {
                        if (nameIndex >= 0) {
                            displayName = cursor.getString(nameIndex) ?: displayName
                        }
                        if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                            sizeBytes = cursor.getLong(sizeIndex)
                        }
                    }
                }

                var durationMs = 0L
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    val durationStr =
                        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    durationMs = durationStr?.toLongOrNull() ?: 0L
                } catch (_: Exception) {
                    // Some cloud/SAF URIs may omit duration metadata; keep 0L gracefully.
                    durationMs = 0L
                } finally {
                    try {
                        retriever.release()
                    } catch (_: Exception) {
                    }
                }

                Result.success(
                    VideoMetadata(
                        uri = uri,
                        displayName = displayName,
                        durationMs = durationMs,
                        sizeBytes = sizeBytes,
                        mimeType = mimeType
                    )
                )
            } catch (e: SecurityException) {
                Result.failure(
                    IllegalStateException("دسترسی به فایل ویدیو مجاز نیست. لطفاً دوباره انتخاب کنید.", e)
                )
            } catch (e: Exception) {
                Result.failure(
                    IllegalStateException("خطا در خواندن اطلاعات فایل ویدیویی انتخاب‌شده.", e)
                )
            }
        }
}
