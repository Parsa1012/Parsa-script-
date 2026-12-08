package com.example.data.srt

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

sealed interface SaveOutcome {
    data class SavedToDownloads(val fileName: String, val uri: Uri) : SaveOutcome
    data class RequiresSafDocumentPicker(val suggestedFileName: String) : SaveOutcome
}

/**
 * Handles zero-permission .srt saving to Downloads (MediaStore on API 29+, SAF fallback on API < 29)
 * and FileProvider URI preparation for Android's Share Sheet.
 */
object SrtFileStorage {

    suspend fun saveToDownloads(
        context: Context,
        fileName: String,
        srtContent: String
    ): Result<SaveOutcome> = withContext(Dispatchers.IO) {
        if (srtContent.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("محتوای فایل زیرنویس خالی است.")
            )
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return@withContext Result.success(SaveOutcome.RequiresSafDocumentPicker(fileName))
        }

        try {
            val resolver = context.contentResolver
            val contentValues = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/x-subrip")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }

            val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val itemUri = resolver.insert(collection, contentValues)
                ?: return@withContext Result.failure(
                    IllegalStateException("امکان ایجاد فایل در پوشه Downloads وجود ندارد.")
                )

            resolver.openOutputStream(itemUri)?.use { outputStream ->
                outputStream.write(srtContent.toByteArray(Charsets.UTF_8))
                outputStream.flush()
            } ?: run {
                resolver.delete(itemUri, null, null)
                return@withContext Result.failure(
                    IllegalStateException("امکان نوشتن در پوشه Downloads وجود ندارد.")
                )
            }

            contentValues.clear()
            contentValues.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(itemUri, contentValues, null, null)

            Result.success(SaveOutcome.SavedToDownloads(fileName, itemUri))
        } catch (e: SecurityException) {
            Result.failure(IllegalStateException("دسترسی به حافظه برای ذخیره فایل وجود ندارد.", e))
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("خطا در ذخیره فایل زیرنویس در پوشه Downloads.", e)
            )
        }
    }

    suspend fun writeToUri(
        context: Context,
        uri: Uri,
        srtContent: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(srtContent.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return@withContext Result.failure(
                IllegalStateException("امکان باز کردن مسیر انتخاب‌شده برای ذخیره وجود ندارد.")
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(IllegalStateException("ذخیره فایل در مسیر انتخاب‌شده ناموفق بود.", e))
        }
    }

    suspend fun createShareableUri(
        context: Context,
        fileName: String,
        srtContent: String
    ): Result<Uri> = withContext(Dispatchers.IO) {
        if (srtContent.isBlank()) {
            return@withContext Result.failure(
                IllegalArgumentException("محتوای فایل زیرنویس برای اشتراک‌گذاری خالی است.")
            )
        }
        try {
            val subtitleDir = File(context.cacheDir, "subtitles").apply { mkdirs() }
            val targetFile = File(subtitleDir, fileName)
            targetFile.writeText(srtContent, Charsets.UTF_8)

            val contentUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                targetFile
            )
            Result.success(contentUri)
        } catch (e: Exception) {
            Result.failure(IllegalStateException("خطا در آماده‌سازی فایل برای اشتراک‌گذاری.", e))
        }
    }
}
