package com.example.data.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

data class AudioChunkPayload(
    val bytes: ByteArray,
    val mimeType: String,
    val startMs: Long,
    val endMs: Long
)

/**
 * Extracts a compact audio-only segment [startMs, endMs] from a local video Uri
 * using Android's native MediaExtractor + MediaMuxer so chunked look-ahead AI processing
 * stays fast and lightweight without uploading the full video file.
 */
object AudioChunkExtractor {

    private const val MAX_INLINE_BYTES = 15 * 1024 * 1024

    suspend fun extractChunk(
        context: Context,
        videoUri: Uri,
        startMs: Long,
        endMs: Long
    ): Result<AudioChunkPayload> = withContext(Dispatchers.IO) {
        val safeStartMs = startMs.coerceAtLeast(0L)
        val safeEndMs = endMs.coerceAtLeast(safeStartMs + 1_000L)
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var tempFile: File? = null

        try {
            extractor.setDataSource(context, videoUri, null)

            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    audioFormat = format
                    break
                }
            }

            if (audioTrackIndex == -1 || audioFormat == null) {
                return@withContext Result.failure(
                    IllegalStateException("تراک صوتی در این فایل ویدیویی یافت نشد.")
                )
            }

            val audioMime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            val useWebm = audioMime.contains("opus", ignoreCase = true) ||
                audioMime.contains("vorbis", ignoreCase = true)
            val outputFormat = if (useWebm) {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            } else {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            }
            val outputExt = if (useWebm) "webm" else "m4a"
            val outputMime = if (useWebm) "audio/webm" else "audio/mp4"

            val chunkDir = File(context.cacheDir, "audio_chunks").apply { mkdirs() }
            tempFile = File(chunkDir, "chunk_${safeStartMs}_${safeEndMs}.$outputExt")
            if (tempFile.exists()) tempFile.delete()

            extractor.selectTrack(audioTrackIndex)
            extractor.seekTo(safeStartMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            muxer = MediaMuxer(tempFile.absolutePath, outputFormat)
            val muxerTrackIndex = muxer.addTrack(audioFormat)
            muxer.start()

            val maxInputSize = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(64 * 1024)
            } else {
                256 * 1024
            }
            val buffer = ByteBuffer.allocate(maxInputSize)
            val bufferInfo = MediaCodec.BufferInfo()
            val startUs = safeStartMs * 1000L
            val endUs = safeEndMs * 1000L
            var firstSampleUs = -1L
            var sampleCount = 0

            while (true) {
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break

                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs > endUs) break

                if (sampleTimeUs >= startUs || sampleCount == 0) {
                    if (firstSampleUs < 0L) {
                        firstSampleUs = sampleTimeUs
                    }
                    bufferInfo.offset = 0
                    bufferInfo.size = sampleSize
                    bufferInfo.presentationTimeUs = (sampleTimeUs - firstSampleUs).coerceAtLeast(0L)
                    bufferInfo.flags = extractor.sampleFlags
                    muxer.writeSampleData(muxerTrackIndex, buffer, bufferInfo)
                    sampleCount++
                }

                extractor.advance()
            }

            muxer.stop()
            muxer.release()
            muxer = null

            if (sampleCount == 0 || !tempFile.exists() || tempFile.length() == 0L) {
                return@withContext Result.failure(
                    IllegalStateException("صدایی در این بازه زمانی از ویدیو یافت نشد.")
                )
            }

            val bytes = tempFile.readBytes()
            if (bytes.size > MAX_INLINE_BYTES) {
                return@withContext Result.failure(
                    IllegalStateException("حجم قطعه صوتی بیش از حد مجاز است.")
                )
            }

            Result.success(
                AudioChunkPayload(
                    bytes = bytes,
                    mimeType = outputMime,
                    startMs = safeStartMs,
                    endMs = safeEndMs
                )
            )
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    "خطا در استخراج صدای قطعه ویدیو: ${e.localizedMessage ?: "فرمت پشتیبانی نشد"}",
                    e
                )
            )
        } finally {
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
            try {
                extractor.release()
            } catch (_: Exception) {
            }
            try {
                tempFile?.delete()
            } catch (_: Exception) {
            }
        }
    }
}
