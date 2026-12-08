package com.example.data.cache

import android.content.Context
import com.example.model.SubtitleCue
import com.example.model.VideoMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class CachedVideoProject(
    val cues: List<SubtitleCue>,
    val bufferedChunkIndices: Set<Int>
)

/**
 * Automatically saves and restores transcribed/translated subtitle cues and buffered chunks
 * per video signature (filename + size + duration) so user progress survives app restarts.
 */
object VideoProjectCacheStore {

    private const val CACHE_DIR_NAME = "subtitle_project_cache"
    private val ioMutex = Mutex()

    suspend fun save(
        context: Context,
        video: VideoMetadata,
        cues: List<SubtitleCue>,
        bufferedChunkIndices: Set<Int>
    ) = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            try {
                val file = cacheFileFor(context, video)
                if (cues.isEmpty() && bufferedChunkIndices.isEmpty()) {
                    if (file.exists()) file.delete()
                    return@withLock
                }

                val root = JSONObject().apply {
                    put("displayName", video.displayName)
                    put("durationMs", video.durationMs)
                    put("sizeBytes", video.sizeBytes)
                    put(
                        "bufferedChunks",
                        JSONArray().apply { bufferedChunkIndices.sorted().forEach { put(it) } }
                    )
                    put(
                        "cues",
                        JSONArray().apply {
                            cues.forEach { cue ->
                                put(
                                    JSONObject().apply {
                                        put("index", cue.index)
                                        put("startTimeMs", cue.startTimeMs)
                                        put("endTimeMs", cue.endTimeMs)
                                        put("englishText", cue.englishText)
                                        put("persianText", cue.persianText)
                                    }
                                )
                            }
                        }
                    )
                }
                file.writeText(root.toString(), Charsets.UTF_8)
            } catch (_: Exception) {
            }
        }
    }

    suspend fun load(
        context: Context,
        video: VideoMetadata
    ): CachedVideoProject? = withContext(Dispatchers.IO) {
        try {
            val file = cacheFileFor(context, video)
            if (!file.exists()) return@withContext null

            val root = JSONObject(file.readText(Charsets.UTF_8))
            val chunksArr = root.optJSONArray("bufferedChunks") ?: JSONArray()
            val chunks = (0 until chunksArr.length()).map { chunksArr.getInt(it) }.toSet()

            val cuesArr = root.optJSONArray("cues") ?: JSONArray()
            val cues = (0 until cuesArr.length()).mapNotNull { i ->
                val obj = cuesArr.optJSONObject(i) ?: return@mapNotNull null
                SubtitleCue(
                    index = obj.optInt("index", i + 1),
                    startTimeMs = obj.optLong("startTimeMs", 0L),
                    endTimeMs = obj.optLong("endTimeMs", 1_000L),
                    englishText = obj.optString("englishText", ""),
                    persianText = obj.optString("persianText", "")
                )
            }

            if (cues.isEmpty()) null else CachedVideoProject(cues, chunks)
        } catch (_: Exception) {
            null
        }
    }

    suspend fun clear(context: Context, video: VideoMetadata) = withContext(Dispatchers.IO) {
        try {
            val file = cacheFileFor(context, video)
            if (file.exists()) file.delete()
        } catch (_: Exception) {
        }
    }

    private fun cacheFileFor(context: Context, video: VideoMetadata): File {
        val dir = File(context.filesDir, CACHE_DIR_NAME).apply { mkdirs() }
        val signature = "${video.displayName}|${video.sizeBytes}|${video.durationMs}"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(signature.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(24)
        return File(dir, "$digest.json")
    }
}
