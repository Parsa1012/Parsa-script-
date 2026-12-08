package com.example.data.media

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

data class AudioChunkPayload(
    val bytes: ByteArray,
    val mimeType: String,
    val startMs: Long,
    val endMs: Long
)

/**
 * Extracts a compact audio-only segment [startMs, endMs] from a local video Uri.
 * - Uses SEEK_TO_PREVIOUS_SYNC and skips pre-start samples so chunk timestamps never drift.
 * - Directly remuxes AAC -> M4A or Opus/Vorbis -> WebM without re-encoding for instant speed.
 * - Falls back to MediaCodec PCM -> WAV decoding when a video contains AC3/EAC3/MP3/FLAC audio
 *   (common in .mkv and .avi files) so Android MediaMuxer never fails on unsupported codecs.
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

            val audioMime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
            val canDirectRemuxWebm = audioMime.contains("opus") || audioMime.contains("vorbis")
            val canDirectRemuxMp4 = audioMime.contains("mp4a") || audioMime.contains("aac")

            if (!canDirectRemuxWebm && !canDirectRemuxMp4) {
                extractor.release()
                return@withContext extractAsWavFallback(context, videoUri, safeStartMs, safeEndMs)
            }

            val outputFormat = if (canDirectRemuxWebm) {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            } else {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            }
            val outputExt = if (canDirectRemuxWebm) "webm" else "m4a"
            val outputMime = if (canDirectRemuxWebm) "audio/webm" else "audio/mp4"

            val chunkDir = File(context.cacheDir, "audio_chunks").apply { mkdirs() }
            tempFile = File(chunkDir, "chunk_${safeStartMs}_${safeEndMs}.$outputExt")
            if (tempFile.exists()) tempFile.delete()

            extractor.selectTrack(audioTrackIndex)
            extractor.seekTo(safeStartMs * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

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

                // Wait until we reach the requested segment start so timestamps remain contiguous.
                if (sampleTimeUs >= startUs) {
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
                // Retry via PCM WAV decode in case sync frames skipped past short segment.
                return@withContext extractAsWavFallback(context, videoUri, safeStartMs, safeEndMs)
            }

            val bytes = tempFile.readBytes()
            if (bytes.size > MAX_INLINE_BYTES) {
                return@withContext Result.failure(
                    IllegalStateException("حجم قطعه صوتی بیش از حد مجاز است. مدت قطعه را در تنظیمات کوتاه‌تر کنید.")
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
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
            muxer = null
            // Attempt MediaCodec decode to WAV as universal fallback for container/muxer quirks.
            val fallback = extractAsWavFallback(context, videoUri, safeStartMs, safeEndMs)
            if (fallback.isSuccess) return@withContext fallback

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

    private fun extractAsWavFallback(
        context: Context,
        videoUri: Uri,
        safeStartMs: Long,
        safeEndMs: Long
    ): Result<AudioChunkPayload> {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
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
                return Result.failure(IllegalStateException("تراک صوتی در این فایل ویدیویی یافت نشد."))
            }

            val mime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            var sampleRate = audioFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, 44100)
            var channelCount = audioFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, 1)

            extractor.selectTrack(audioTrackIndex)
            extractor.seekTo(safeStartMs * 1000L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(audioFormat, null, null, 0)
            codec.start()

            val pcmStream = ByteArrayOutputStream()
            val bufferInfo = MediaCodec.BufferInfo()
            val startUs = safeStartMs * 1000L
            val endUs = safeEndMs * 1000L
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inputBuf = codec.getInputBuffer(inIdx)
                        if (inputBuf != null) {
                            val size = extractor.readSampleData(inputBuf, 0)
                            val sampleTimeUs = extractor.sampleTime
                            if (size < 0 || sampleTimeUs > endUs + 500_000L) {
                                codec.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, size, sampleTimeUs, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0 &&
                            bufferInfo.presentationTimeUs in startUs..endUs
                        ) {
                            val chunk = ByteArray(bufferInfo.size)
                            outBuf.position(bufferInfo.offset)
                            outBuf.get(chunk)
                            pcmStream.write(chunk)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 ||
                            bufferInfo.presentationTimeUs > endUs
                        ) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val newFormat = codec.outputFormat
                        sampleRate = newFormat.getIntegerOrDefault(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                        channelCount = newFormat.getIntegerOrDefault(MediaFormat.KEY_CHANNEL_COUNT, channelCount)
                    }
                }
            }

            val pcmBytes = pcmStream.toByteArray()
            if (pcmBytes.isEmpty()) {
                return Result.failure(IllegalStateException("صدایی در این بازه زمانی از ویدیو یافت نشد."))
            }

            val safeChannels = channelCount.coerceAtLeast(1)
            val monoPcm = if (safeChannels > 1) {
                downmixMultichannel16BitToMono(pcmBytes, safeChannels)
            } else {
                pcmBytes
            }
            val (finalPcm, finalSampleRate) = if (sampleRate > 24_000) {
                downsampleMono16BitHalf(monoPcm) to (sampleRate / 2)
            } else {
                monoPcm to sampleRate
            }

            val wavBytes = wrapPcmAsWav(finalPcm, finalSampleRate, 1)
            if (wavBytes.size > MAX_INLINE_BYTES) {
                return Result.failure(
                    IllegalStateException("حجم قطعه صوتی WAV بیش از حد مجاز است. مدت قطعه را کاهش دهید.")
                )
            }

            return Result.success(
                AudioChunkPayload(
                    bytes = wavBytes,
                    mimeType = "audio/wav",
                    startMs = safeStartMs,
                    endMs = safeEndMs
                )
            )
        } catch (e: Exception) {
            return Result.failure(
                IllegalStateException(
                    "کدک صوتی این ویدیو قابل استخراج نبود: ${e.localizedMessage ?: "خطای MediaCodec"}",
                    e
                )
            )
        } finally {
            try {
                codec?.stop()
            } catch (_: Exception) {
            }
            try {
                codec?.release()
            } catch (_: Exception) {
            }
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun downmixMultichannel16BitToMono(pcmBytes: ByteArray, channels: Int): ByteArray {
        val frameByteSize = channels * 2
        if (frameByteSize <= 0 || pcmBytes.size < frameByteSize) return pcmBytes
        val frameCount = pcmBytes.size / frameByteSize
        val src = ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = ByteBuffer.allocate(frameCount * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until frameCount) {
            var sum = 0L
            for (c in 0 until channels) {
                sum += src.short.toLong()
            }
            val avg = (sum / channels).coerceIn(Short.MIN_VALUE.toLong(), Short.MAX_VALUE.toLong()).toShort()
            out.putShort(avg)
        }
        return out.array()
    }

    private fun downsampleMono16BitHalf(monoBytes: ByteArray): ByteArray {
        val sampleCount = monoBytes.size / 2
        val halfCount = sampleCount / 2
        if (halfCount <= 0) return monoBytes
        val src = ByteBuffer.wrap(monoBytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = ByteBuffer.allocate(halfCount * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until halfCount) {
            val s1 = src.short.toInt()
            val s2 = src.short.toInt()
            out.putShort(((s1 + s2) / 2).toShort())
        }
        return out.array()
    }

    private fun MediaFormat.getIntegerOrDefault(key: String, defaultValue: Int): Int {
        return if (containsKey(key)) getInteger(key) else defaultValue
    }

    private fun wrapPcmAsWav(pcmBytes: ByteArray, sampleRate: Int, channels: Int): ByteArray {
        val bitsPerSample = 16
        val byteRate = sampleRate * channels * (bitsPerSample / 8)
        val blockAlign = channels * (bitsPerSample / 8)
        val totalDataLen = pcmBytes.size + 36
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(totalDataLen)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1.toShort()) // PCM
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(pcmBytes.size)
        }.array()

        return header + pcmBytes
    }
}
