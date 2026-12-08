package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.GeminiSubtitleAiRepository
import com.example.data.ai.KeyOutcomeUpdate
import com.example.data.cache.VideoProjectCacheStore
import com.example.data.media.AudioChunkExtractor
import com.example.data.settings.AiSettingsStore
import com.example.data.srt.SaveOutcome
import com.example.data.srt.SrtFileStorage
import com.example.data.srt.SrtFormatter
import com.example.data.srt.VideoInspector
import com.example.model.AiTaskType
import com.example.model.FailoverTrace
import com.example.model.LiveWatchMode
import com.example.model.PreviewMode
import com.example.model.ProcessingStage
import com.example.model.ProcessingUiState
import com.example.model.SubtitleCue
import com.example.model.SubtitleExportFormat
import com.example.model.SubtitleStudioUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface SubtitleSideEffect {
    data class ShowMessage(val message: String) : SubtitleSideEffect
    data class LaunchSafSave(val suggestedFileName: String, val mimeType: String) : SubtitleSideEffect
    data class LaunchShareSheet(
        val contentUri: Uri,
        val fileName: String,
        val mimeType: String
    ) : SubtitleSideEffect
    data object PauseVideo : SubtitleSideEffect
    data object ResumeVideo : SubtitleSideEffect
    data class SeekVideoTo(val positionMs: Long) : SubtitleSideEffect
}

class SubtitleViewModel(
    application: Application
) : AndroidViewModel(application) {

    private val settingsStore = AiSettingsStore(application.applicationContext)
    private val geminiRepo = GeminiSubtitleAiRepository()

    private val _uiState = MutableStateFlow(SubtitleStudioUiState())
    val uiState: StateFlow<SubtitleStudioUiState> = _uiState.asStateFlow()

    private val _sideEffects = MutableSharedFlow<SubtitleSideEffect>(extraBufferCapacity = 12)
    val sideEffects: SharedFlow<SubtitleSideEffect> = _sideEffects.asSharedFlow()

    private var batchJob: Job? = null
    private var liveChunkJob: Job? = null
    private var prefetchJob: Job? = null
    private val chunkMutex = Mutex()
    private val inFlightChunks = mutableSetOf<Int>()

    init {
        viewModelScope.launch {
            settingsStore.settingsFlow.collect { settings ->
                _uiState.update { it.copy(aiSettings = settings) }
            }
        }
    }

    fun openSettings() {
        _uiState.update { it.copy(showSettingsDialog = true, connectionTestResult = null) }
    }

    fun closeSettings() {
        _uiState.update { it.copy(showSettingsDialog = false) }
    }

    fun addApiKey(label: String, key: String) {
        viewModelScope.launch { settingsStore.addApiKey(label, key) }
    }

    fun removeApiKey(id: String) {
        viewModelScope.launch { settingsStore.removeApiKey(id) }
    }

    fun toggleApiKey(id: String, enabled: Boolean) {
        viewModelScope.launch { settingsStore.toggleApiKey(id, enabled) }
    }

    fun moveApiKey(id: String, direction: Int) {
        viewModelScope.launch { settingsStore.moveApiKey(id, direction) }
    }

    fun resetKeyCooldowns() {
        viewModelScope.launch {
            settingsStore.resetAllKeyCooldowns()
            _sideEffects.tryEmit(SubtitleSideEffect.ShowMessage("وضعیت تمام کلیدها بازنشانی شد."))
        }
    }

    fun updateModelsForTask(task: AiTaskType, models: List<String>) {
        viewModelScope.launch { settingsStore.setModelsForTask(task, models) }
    }

    fun setAutoFailover(enabled: Boolean) {
        viewModelScope.launch { settingsStore.setAutoFailover(enabled) }
    }

    fun setChunkDurationSeconds(seconds: Int) {
        viewModelScope.launch {
            settingsStore.setChunkDurationSec(seconds)
            _uiState.update { it.copy(bufferedChunkIndices = emptySet()) }
        }
    }

    fun setSubtitleAppearance(fontSizeSp: Float, showBilingual: Boolean) {
        viewModelScope.launch { settingsStore.setSubtitleAppearance(fontSizeSp, showBilingual) }
    }

    fun setDubbingAudioSettings(speechRate: Float, originalVolumeDuck: Float) {
        viewModelScope.launch {
            settingsStore.setDubbingAudioSettings(speechRate, originalVolumeDuck)
        }
    }

    private suspend fun handleKeyOutcome(outcome: KeyOutcomeUpdate) {
        settingsStore.recordKeyOutcome(
            id = outcome.keyId,
            status = outcome.status,
            message = outcome.message,
            isSuccess = outcome.isSuccess,
            cooldownMs = outcome.cooldownMs
        )
    }

    fun testAiConnection() {
        viewModelScope.launch {
            _uiState.update { it.copy(isTestingConnection = true, connectionTestResult = null) }
            val result = geminiRepo.testConnection(
                settings = _uiState.value.aiSettings,
                onKeyOutcome = ::handleKeyOutcome
            )
            result.onSuccess { trace ->
                val switchSuffix = trace.switchedInfo?.let { " ($it)" }.orEmpty()
                _uiState.update {
                    it.copy(
                        isTestingConnection = false,
                        lastFailoverTrace = trace,
                        connectionTestResult = "اتصال موفق با ${trace.modelUsed} و ${trace.keyLabel}$switchSuffix"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isTestingConnection = false,
                        connectionTestResult = err.message ?: "خطا در برقراری ارتباط با Gemini"
                    )
                }
            }
        }
    }

    fun onVideoSelected(context: Context, uri: Uri) {
        cancelAllWork()
        viewModelScope.launch {
            val appCtx = context.applicationContext
            runCatching {
                appCtx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            VideoInspector.inspect(appCtx, uri)
                .onSuccess { metadata ->
                    val cached = VideoProjectCacheStore.load(appCtx, metadata)
                    val format = _uiState.value.exportFormat
                    if (cached != null) {
                        val rawFormatted = SrtFormatter.formatCues(cached.cues, format)
                        _uiState.update {
                            it.copy(
                                selectedVideo = metadata,
                                batchProgressText = null,
                                subtitleSearchQuery = "",
                                totalTimeShiftMs = 0L,
                                currentPlaybackMs = 0L,
                                liveWatchMode = LiveWatchMode.NORMAL,
                                isChunkBuffering = false,
                                bufferingMessage = null,
                                activeCueIndex = null,
                                activeSubtitleText = null,
                                activeEnglishText = null,
                                lastFailoverTrace = null,
                                bufferedChunkIndices = cached.bufferedChunkIndices,
                                liveCues = cached.cues,
                                processingState = ProcessingUiState.Ready(
                                    cues = cached.cues,
                                    rawSrt = rawFormatted
                                ),
                                lastSavedFileName = null
                            )
                        }
                        _sideEffects.tryEmit(
                            SubtitleSideEffect.ShowMessage(
                                "پروژه قبلی این ویدیو بازیابی شد (${cached.cues.size} قطعه زیرنویس)"
                            )
                        )
                    } else {
                        _uiState.update {
                            it.copy(
                                selectedVideo = metadata,
                                processingState = ProcessingUiState.Idle,
                                batchProgressText = null,
                                subtitleSearchQuery = "",
                                totalTimeShiftMs = 0L,
                                currentPlaybackMs = 0L,
                                liveWatchMode = LiveWatchMode.NORMAL,
                                isChunkBuffering = false,
                                bufferingMessage = null,
                                activeCueIndex = null,
                                activeSubtitleText = null,
                                activeEnglishText = null,
                                lastFailoverTrace = null,
                                bufferedChunkIndices = emptySet(),
                                liveCues = emptyList(),
                                lastSavedFileName = null
                            )
                        }
                    }
                }
                .onFailure { error ->
                    val message = error.message ?: "خطا در خواندن فایل ویدیو."
                    _uiState.update {
                        it.copy(processingState = ProcessingUiState.Error(message))
                    }
                    _sideEffects.tryEmit(SubtitleSideEffect.ShowMessage(message))
                }
        }
    }

    fun setLiveWatchMode(mode: LiveWatchMode, currentPositionMs: Long) {
        if (_uiState.value.selectedVideo == null) {
            _sideEffects.tryEmit(SubtitleSideEffect.ShowMessage("لطفاً ابتدا یک ویدیو انتخاب کنید."))
            return
        }

        if (mode != LiveWatchMode.NORMAL &&
            _uiState.value.aiSettings.apiKeys.none { it.enabled && it.key.isNotBlank() }
        ) {
            _sideEffects.tryEmit(
                SubtitleSideEffect.ShowMessage(
                    "ابتدا از بخش تنظیمات حداقل یک کلید Google AI API اضافه کنید."
                )
            )
            openSettings()
            return
        }

        val previousMode = _uiState.value.liveWatchMode
        liveChunkJob?.cancel()
        prefetchJob?.cancel()
        inFlightChunks.clear()

        val shouldResetBuffer = previousMode != mode &&
            previousMode != LiveWatchMode.NORMAL &&
            mode != LiveWatchMode.NORMAL

        _uiState.update {
            it.copy(
                liveWatchMode = mode,
                isChunkBuffering = false,
                bufferingMessage = null,
                bufferedChunkIndices = if (shouldResetBuffer) emptySet() else it.bufferedChunkIndices
            )
        }

        if (mode != LiveWatchMode.NORMAL) {
            ensureChunkReadyForPlayback(positionMs = currentPositionMs, forceImmediate = true)
        }
    }

    fun seekToCue(startTimeMs: Long) {
        _sideEffects.tryEmit(SubtitleSideEffect.SeekVideoTo(startTimeMs.coerceAtLeast(0L)))
    }

    fun onPlayerPositionTick(positionMs: Long, isPlaying: Boolean): SubtitleCue? {
        val state = _uiState.value
        val cuesToDisplay = state.liveCues.ifEmpty {
            (state.processingState as? ProcessingUiState.Ready)?.cues.orEmpty()
        }

        val matchingCue = cuesToDisplay.firstOrNull { cue ->
            positionMs in cue.startTimeMs..cue.endTimeMs
        }

        val newIdx = matchingCue?.index
        val newFa = matchingCue?.persianText
        val newEn = matchingCue?.englishText
        if (newIdx != state.activeCueIndex ||
            newFa != state.activeSubtitleText ||
            newEn != state.activeEnglishText ||
            kotlin.math.abs(positionMs - state.currentPlaybackMs) >= 200L
        ) {
            _uiState.update {
                it.copy(
                    currentPlaybackMs = positionMs,
                    activeCueIndex = newIdx,
                    activeSubtitleText = newFa,
                    activeEnglishText = newEn
                )
            }
        }

        if (state.liveWatchMode != LiveWatchMode.NORMAL && state.selectedVideo != null) {
            val chunkDurationMs = state.aiSettings.chunkDurationSec * 1000L
            val currentChunkIdx = (positionMs / chunkDurationMs).toInt().coerceAtLeast(0)

            if (currentChunkIdx !in state.bufferedChunkIndices) {
                if (isPlaying || !state.isChunkBuffering) {
                    ensureChunkReadyForPlayback(positionMs = positionMs, forceImmediate = true)
                }
            } else {
                val chunkEndMs = (currentChunkIdx + 1) * chunkDurationMs
                val videoDurationMs = state.selectedVideo.durationMs
                val hasNextChunk = videoDurationMs <= 0L || chunkEndMs < videoDurationMs
                if (hasNextChunk && (currentChunkIdx + 1) !in state.bufferedChunkIndices) {
                    prefetchNextChunk(currentChunkIdx + 1)
                }
            }
        }

        return matchingCue
    }

    private fun ensureChunkReadyForPlayback(positionMs: Long, forceImmediate: Boolean) {
        val state = _uiState.value
        val video = state.selectedVideo ?: return
        val mode = state.liveWatchMode
        if (mode == LiveWatchMode.NORMAL) return

        val chunkDurationMs = state.aiSettings.chunkDurationSec * 1000L
        val chunkIndex = (positionMs / chunkDurationMs).toInt().coerceAtLeast(0)
        if (chunkIndex in state.bufferedChunkIndices) return
        if (!forceImmediate && liveChunkJob?.isActive == true) return

        liveChunkJob?.cancel()
        liveChunkJob = viewModelScope.launch {
            _sideEffects.tryEmit(SubtitleSideEffect.PauseVideo)

            val chunkStartMs = chunkIndex * chunkDurationMs
            val videoDuration = video.durationMs
            val chunkEndMs = if (videoDuration > 0L) {
                (chunkStartMs + chunkDurationMs).coerceAtMost(videoDuration)
            } else {
                chunkStartMs + chunkDurationMs
            }

            if (chunkEndMs <= chunkStartMs) {
                _uiState.update { it.copy(isChunkBuffering = false, bufferingMessage = null) }
                _sideEffects.tryEmit(SubtitleSideEffect.ResumeVideo)
                return@launch
            }

            val actionLabel = if (mode == LiveWatchMode.LIVE_DUB) {
                "در حال دوبله زنده قطعه"
            } else {
                "در حال ساخت زیرنویس قطعه"
            }
            _uiState.update {
                it.copy(
                    isChunkBuffering = true,
                    bufferingMessage = "$actionLabel ${SrtFormatter.formatDurationReadable(chunkStartMs)} تا ${SrtFormatter.formatDurationReadable(chunkEndMs)}..."
                )
            }

            val result = processSingleChunk(
                videoUri = video.uri,
                chunkIndex = chunkIndex,
                startMs = chunkStartMs,
                endMs = chunkEndMs,
                mode = mode
            )

            result.onSuccess {
                _uiState.update {
                    it.copy(
                        isChunkBuffering = false,
                        bufferingMessage = null
                    )
                }
                _sideEffects.tryEmit(SubtitleSideEffect.ResumeVideo)

                val nextStartMs = (chunkIndex + 1) * chunkDurationMs
                if (videoDuration <= 0L || nextStartMs < videoDuration) {
                    prefetchNextChunk(chunkIndex + 1)
                }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isChunkBuffering = false,
                        bufferingMessage = null,
                        liveWatchMode = LiveWatchMode.NORMAL,
                        processingState = ProcessingUiState.Error(
                            error.message ?: "خطا در پردازش زنده ویدیو."
                        )
                    )
                }
                _sideEffects.tryEmit(
                    SubtitleSideEffect.ShowMessage(
                        error.message ?: "خطا در پردازش زنده ویدیو."
                    )
                )
            }
        }
    }

    private fun prefetchNextChunk(nextChunkIndex: Int) {
        val state = _uiState.value
        val video = state.selectedVideo ?: return
        val mode = state.liveWatchMode
        if (mode == LiveWatchMode.NORMAL) return
        if (nextChunkIndex in state.bufferedChunkIndices) return
        if (prefetchJob?.isActive == true) return

        val chunkDurationMs = state.aiSettings.chunkDurationSec * 1000L
        val startMs = nextChunkIndex * chunkDurationMs
        val endMs = if (video.durationMs > 0L) {
            (startMs + chunkDurationMs).coerceAtMost(video.durationMs)
        } else {
            startMs + chunkDurationMs
        }
        if (endMs <= startMs) return

        prefetchJob = viewModelScope.launch {
            processSingleChunk(
                videoUri = video.uri,
                chunkIndex = nextChunkIndex,
                startMs = startMs,
                endMs = endMs,
                mode = mode
            )
        }
    }

    private suspend fun processSingleChunk(
        videoUri: Uri,
        chunkIndex: Int,
        startMs: Long,
        endMs: Long,
        mode: LiveWatchMode
    ): Result<Unit> {
        val shouldRun = chunkMutex.withLock {
            if (chunkIndex in _uiState.value.bufferedChunkIndices || chunkIndex in inFlightChunks) {
                false
            } else {
                inFlightChunks.add(chunkIndex)
                true
            }
        }
        if (!shouldRun) return Result.success(Unit)

        return try {
            val chunkPayload = AudioChunkExtractor.extractChunk(
                context = getApplication<Application>().applicationContext,
                videoUri = videoUri,
                startMs = startMs,
                endMs = endMs
            ).getOrElse { return Result.failure(it) }

            val currentState = _uiState.value
            val precedingContext = currentState.liveCues
                .filter { it.endTimeMs <= startMs + 500L }
                .sortedBy { it.startTimeMs }
                .takeLast(3)

            val aiResult = if (mode == LiveWatchMode.LIVE_DUB) {
                geminiRepo.liveDubAudioChunk(
                    chunk = chunkPayload,
                    targetLanguage = currentState.aiSettings.targetLanguage,
                    settings = currentState.aiSettings,
                    previousCuesContext = precedingContext,
                    onKeyOutcome = ::handleKeyOutcome
                )
            } else {
                geminiRepo.transcribeAudioChunk(
                    chunk = chunkPayload,
                    targetLanguage = currentState.aiSettings.targetLanguage,
                    settings = currentState.aiSettings,
                    previousCuesContext = precedingContext,
                    onKeyOutcome = ::handleKeyOutcome
                )
            }

            aiResult.map { chunkOut ->
                mergeChunkCues(
                    chunkIndex = chunkIndex,
                    chunkStartMs = startMs,
                    chunkEndMs = endMs,
                    newCues = chunkOut.cues,
                    trace = chunkOut.trace
                )
            }
        } finally {
            chunkMutex.withLock {
                inFlightChunks.remove(chunkIndex)
            }
        }
    }

    private fun mergeChunkCues(
        chunkIndex: Int,
        chunkStartMs: Long,
        chunkEndMs: Long,
        newCues: List<SubtitleCue>,
        trace: FailoverTrace
    ) {
        _uiState.update { state ->
            val retained = state.liveCues.filter { existing ->
                existing.startTimeMs < chunkStartMs || existing.startTimeMs >= chunkEndMs
            }
            val merged = (retained + newCues)
                .sortedBy { it.startTimeMs }
                .mapIndexed { idx, cue -> cue.copy(index = idx + 1) }

            val formatted = SrtFormatter.formatCues(merged, state.exportFormat)
            val nextReady = if (merged.isNotEmpty()) {
                ProcessingUiState.Ready(cues = merged, rawSrt = formatted)
            } else {
                state.processingState
            }

            state.copy(
                liveCues = merged,
                bufferedChunkIndices = state.bufferedChunkIndices + chunkIndex,
                lastFailoverTrace = trace,
                processingState = nextReady
            )
        }
        persistCurrentProjectCache()
    }

    fun translateTranscribedSubtitlesToTargetLanguage(targetLanguage: String) {
        val currentState = _uiState.value
        val sourceCues = currentState.liveCues.ifEmpty {
            (currentState.processingState as? ProcessingUiState.Ready)?.cues.orEmpty()
        }
        if (sourceCues.isEmpty()) {
            _sideEffects.tryEmit(
                SubtitleSideEffect.ShowMessage(
                    "هنوز متنی ترنسکرایب نشده است. ابتدا بخشی از ویدیو را ترنسکرایب کنید."
                )
            )
            return
        }

        viewModelScope.launch {
            settingsStore.setTargetLanguage(targetLanguage)
            _uiState.update {
                it.copy(
                    isTranslatingCues = true,
                    liveWatchMode = if (it.liveWatchMode == LiveWatchMode.LIVE_DUB) {
                        LiveWatchMode.LIVE_TRANSCRIBE
                    } else {
                        it.liveWatchMode
                    }
                )
            }

            val result = geminiRepo.translateCuesColloquial(
                cues = sourceCues,
                targetLanguage = targetLanguage,
                settings = _uiState.value.aiSettings,
                onKeyOutcome = ::handleKeyOutcome
            )

            result.onSuccess { translated ->
                val formatted = SrtFormatter.formatCues(translated.cues, _uiState.value.exportFormat)
                _uiState.update {
                    it.copy(
                        isTranslatingCues = false,
                        liveCues = translated.cues,
                        lastFailoverTrace = translated.trace,
                        processingState = ProcessingUiState.Ready(
                            cues = translated.cues,
                            rawSrt = formatted
                        )
                    )
                }
                persistCurrentProjectCache()
                _sideEffects.tryEmit(
                    SubtitleSideEffect.ShowMessage(
                        "زیرنویس‌ها با لحن روان به «$targetLanguage» ترجمه شدند (${translated.trace.modelUsed})."
                    )
                )
            }.onFailure { err ->
                _uiState.update { it.copy(isTranslatingCues = false) }
                _sideEffects.tryEmit(
                    SubtitleSideEffect.ShowMessage(err.message ?: "خطا در ترجمه زیرنویس.")
                )
            }
        }
    }

    fun startFullFileProcessing() {
        val state = _uiState.value
        val video = state.selectedVideo
        if (video == null) {
            val msg = "لطفاً ابتدا یک فایل ویدیویی انگلیسی انتخاب کنید."
            _uiState.update { it.copy(processingState = ProcessingUiState.Error(msg)) }
            _sideEffects.tryEmit(SubtitleSideEffect.ShowMessage(msg))
            return
        }

        if (state.aiSettings.apiKeys.none { it.enabled && it.key.isNotBlank() }) {
            _sideEffects.tryEmit(
                SubtitleSideEffect.ShowMessage(
                    "ابتدا از بخش تنظیمات حداقل یک کلید Google AI API اضافه کنید."
                )
            )
            openSettings()
            return
        }

        cancelAllWork()
        batchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    liveWatchMode = LiveWatchMode.NORMAL,
                    isChunkBuffering = false,
                    bufferingMessage = null,
                    processingState = ProcessingUiState.Processing(ProcessingStage.PREPARING_VIDEO),
                    batchProgressText = "در حال محاسبه قطعات صوتی...",
                    lastSavedFileName = null
                )
            }

            try {
                val chunkDurationMs = state.aiSettings.chunkDurationSec * 1000L
                val totalDurationMs = if (video.durationMs > 0L) video.durationMs else chunkDurationMs
                val chunkCount = ((totalDurationMs + chunkDurationMs - 1) / chunkDurationMs)
                    .toInt()
                    .coerceAtLeast(1)

                val allCues = mutableListOf<SubtitleCue>()
                val doneChunks = mutableSetOf<Int>()
                var lastTrace: FailoverTrace? = null

                for (chunkIdx in 0 until chunkCount) {
                    val startMs = chunkIdx * chunkDurationMs
                    val endMs = (startMs + chunkDurationMs).coerceAtMost(totalDurationMs)
                    val progressLabel = "قطعه ${chunkIdx + 1} از $chunkCount (${SrtFormatter.formatDurationReadable(startMs)} تا ${SrtFormatter.formatDurationReadable(endMs)})"

                    _uiState.update {
                        it.copy(
                            processingState = ProcessingUiState.Processing(ProcessingStage.EXTRACTING_SPEECH),
                            batchProgressText = "استخراج صدای $progressLabel"
                        )
                    }

                    val chunkPayload = AudioChunkExtractor.extractChunk(
                        context = getApplication<Application>().applicationContext,
                        videoUri = video.uri,
                        startMs = startMs,
                        endMs = endMs
                    ).getOrElse { throw it }

                    _uiState.update {
                        it.copy(
                            processingState = ProcessingUiState.Processing(ProcessingStage.TRANSLATING_PERSIAN),
                            batchProgressText = "ترنسکرایب و ترجمه $progressLabel"
                        )
                    }

                    val chunkRes = geminiRepo.transcribeAudioChunk(
                        chunk = chunkPayload,
                        targetLanguage = _uiState.value.aiSettings.targetLanguage,
                        settings = _uiState.value.aiSettings,
                        previousCuesContext = allCues.takeLast(3),
                        onKeyOutcome = ::handleKeyOutcome
                    ).getOrElse { throw it }

                    allCues.addAll(chunkRes.cues)
                    doneChunks.add(chunkIdx)
                    lastTrace = chunkRes.trace

                    // Save progressive results after every chunk so partial work is never lost.
                    val partialIndexed = allCues
                        .sortedBy { it.startTimeMs }
                        .mapIndexed { idx, cue -> cue.copy(index = idx + 1) }
                    _uiState.update {
                        it.copy(
                            liveCues = partialIndexed,
                            bufferedChunkIndices = doneChunks.toSet(),
                            lastFailoverTrace = lastTrace
                        )
                    }
                    persistCurrentProjectCache()
                }

                _uiState.update {
                    it.copy(
                        processingState = ProcessingUiState.Processing(ProcessingStage.BUILDING_SRT),
                        batchProgressText = "قالب‌بندی نهایی فایل زیرنویس..."
                    )
                }

                val indexedCues = allCues
                    .sortedBy { it.startTimeMs }
                    .mapIndexed { idx, cue -> cue.copy(index = idx + 1) }

                val formatted = SrtFormatter.formatCues(indexedCues, _uiState.value.exportFormat)
                if (formatted.isBlank()) {
                    _uiState.update {
                        it.copy(
                            batchProgressText = null,
                            processingState = ProcessingUiState.Error(
                                "گفتاری در این ویدیو شناسایی نشد یا خروجی زیرنویس خالی بود."
                            )
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            liveCues = indexedCues,
                            lastFailoverTrace = lastTrace,
                            bufferedChunkIndices = doneChunks,
                            batchProgressText = null,
                            processingState = ProcessingUiState.Ready(
                                cues = indexedCues,
                                rawSrt = formatted
                            )
                        )
                    }
                    persistCurrentProjectCache()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "خطا در استخراج و ترجمه زیرنویس ویدیو."
                _uiState.update {
                    it.copy(
                        batchProgressText = null,
                        processingState = ProcessingUiState.Error(msg)
                    )
                }
            }
        }
    }

    fun cancelProcessing() {
        cancelAllWork()
        val existingCues = _uiState.value.liveCues
        _uiState.update {
            it.copy(
                processingState = if (existingCues.isNotEmpty()) {
                    ProcessingUiState.Ready(
                        cues = existingCues,
                        rawSrt = SrtFormatter.formatCues(existingCues, it.exportFormat)
                    )
                } else {
                    ProcessingUiState.Idle
                },
                batchProgressText = null,
                isChunkBuffering = false,
                bufferingMessage = null
            )
        }
    }

    fun clearBufferedSubtitles() {
        cancelAllWork()
        val video = _uiState.value.selectedVideo
        if (video != null) {
            viewModelScope.launch {
                VideoProjectCacheStore.clear(getApplication<Application>().applicationContext, video)
            }
        }
        _uiState.update {
            it.copy(
                liveWatchMode = LiveWatchMode.NORMAL,
                processingState = ProcessingUiState.Idle,
                batchProgressText = null,
                subtitleSearchQuery = "",
                totalTimeShiftMs = 0L,
                isChunkBuffering = false,
                bufferingMessage = null,
                activeCueIndex = null,
                activeSubtitleText = null,
                activeEnglishText = null,
                lastFailoverTrace = null,
                bufferedChunkIndices = emptySet(),
                liveCues = emptyList(),
                lastSavedFileName = null
            )
        }
        _sideEffects.tryEmit(SubtitleSideEffect.ShowMessage("حافظه زیرنویس‌های این ویدیو پاک شد."))
    }

    private fun cancelAllWork() {
        batchJob?.cancel()
        liveChunkJob?.cancel()
        prefetchJob?.cancel()
        inFlightChunks.clear()
    }

    fun setPreviewMode(mode: PreviewMode) {
        _uiState.update { it.copy(previewMode = mode) }
    }

    fun setSubtitleSearchQuery(query: String) {
        _uiState.update { it.copy(subtitleSearchQuery = query) }
    }

    fun setExportFormat(format: SubtitleExportFormat) {
        _uiState.update { state ->
            val currentReady = state.processingState as? ProcessingUiState.Ready
            val updatedReady = currentReady?.let {
                it.copy(rawSrt = SrtFormatter.formatCues(it.cues, format))
            }
            state.copy(
                exportFormat = format,
                processingState = updatedReady ?: state.processingState
            )
        }
    }

    fun updateCuePersianText(cueIndex: Int, newPersianText: String) {
        applyCuesMutation { cues ->
            cues.map { cue ->
                if (cue.index == cueIndex) cue.copy(persianText = newPersianText) else cue
            }
        }
    }

    fun shiftAllCues(deltaMs: Long) {
        if (deltaMs == 0L) return
        _uiState.update { it.copy(totalTimeShiftMs = it.totalTimeShiftMs + deltaMs) }
        applyCuesMutation { cues -> SrtFormatter.shiftCues(cues, deltaMs) }
    }

    fun resetGlobalTimeShift() {
        val currentOffset = _uiState.value.totalTimeShiftMs
        if (currentOffset == 0L) return
        _uiState.update { it.copy(totalTimeShiftMs = 0L) }
        applyCuesMutation { cues -> SrtFormatter.shiftCues(cues, -currentOffset) }
    }

    fun shiftSingleCue(cueIndex: Int, startDeltaMs: Long, endDeltaMs: Long) {
        applyCuesMutation { cues ->
            SrtFormatter.shiftSingleCue(cues, cueIndex, startDeltaMs, endDeltaMs)
        }
    }

    fun alignAllCuesToCueAtCurrentTime(cueIndex: Int) {
        val state = _uiState.value
        val current = state.processingState as? ProcessingUiState.Ready ?: return
        val targetCue = current.cues.firstOrNull { it.index == cueIndex } ?: return
        val delta = SrtFormatter.computeAlignDeltaMs(targetCue, state.currentPlaybackMs)
        if (delta != 0L) {
            shiftAllCues(delta)
            _sideEffects.tryEmit(
                SubtitleSideEffect.ShowMessage(
                    "تمام زیرنویس‌ها به اندازه ${SrtFormatter.formatOffsetReadable(delta)} با لحظه فعلی ویدیو هم‌گام شدند."
                )
            )
        }
    }

    fun alignSingleCueStartToCurrentTime(cueIndex: Int) {
        val state = _uiState.value
        val current = state.processingState as? ProcessingUiState.Ready ?: return
        val targetCue = current.cues.firstOrNull { it.index == cueIndex } ?: return
        val delta = SrtFormatter.computeAlignDeltaMs(targetCue, state.currentPlaybackMs)
        if (delta != 0L) {
            shiftSingleCue(cueIndex, startDeltaMs = delta, endDeltaMs = delta)
        }
    }

    fun deleteCue(cueIndex: Int) {
        applyCuesMutation { cues -> SrtFormatter.deleteCueAndReindex(cues, cueIndex) }
    }

    fun mergeCueWithNext(cueIndex: Int) {
        applyCuesMutation { cues -> SrtFormatter.mergeCueWithNext(cues, cueIndex) }
    }

    private fun applyCuesMutation(transform: (List<SubtitleCue>) -> List<SubtitleCue>) {
        val state = _uiState.value
        val current = state.processingState as? ProcessingUiState.Ready ?: return
        val updatedCues = transform(current.cues)
        if (updatedCues.isEmpty()) {
            _uiState.update {
                it.copy(
                    liveCues = emptyList(),
                    activeCueIndex = null,
                    activeSubtitleText = null,
                    activeEnglishText = null,
                    processingState = ProcessingUiState.Idle
                )
            }
        } else {
            val rebuilt = SrtFormatter.formatCues(updatedCues, state.exportFormat)
            val matching = updatedCues.firstOrNull {
                state.currentPlaybackMs in it.startTimeMs..it.endTimeMs
            }
            _uiState.update {
                it.copy(
                    liveCues = updatedCues,
                    activeCueIndex = matching?.index,
                    activeSubtitleText = matching?.persianText,
                    activeEnglishText = matching?.englishText,
                    processingState = current.copy(cues = updatedCues, rawSrt = rebuilt)
                )
            }
        }
        persistCurrentProjectCache()
    }

    private fun persistCurrentProjectCache() {
        val state = _uiState.value
        val video = state.selectedVideo ?: return
        val cuesToSave = state.liveCues.ifEmpty {
            (state.processingState as? ProcessingUiState.Ready)?.cues.orEmpty()
        }
        val buffered = state.bufferedChunkIndices
        viewModelScope.launch {
            VideoProjectCacheStore.save(
                context = getApplication<Application>().applicationContext,
                video = video,
                cues = cuesToSave,
                bufferedChunkIndices = buffered
            )
        }
    }

    fun saveSrtToDownloads(context: Context) {
        val currentState = _uiState.value
        val ready = currentState.processingState as? ProcessingUiState.Ready ?: return
        val video = currentState.selectedVideo ?: return
        if (ready.rawSrt.isBlank()) {
            _sideEffects.tryEmit(SubtitleSideEffect.ShowMessage("متن زیرنویس برای ذخیره خالی است."))
            return
        }

        val format = currentState.exportFormat
        val suggestedName = SrtFormatter.suggestSubtitleFileName(video.displayName, format)
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            SrtFileStorage.saveToDownloads(
                context = context.applicationContext,
                fileName = suggestedName,
                content = ready.rawSrt,
                mimeType = format.mimeType
            )
                .onSuccess { outcome ->
                    when (outcome) {
                        is SaveOutcome.SavedToDownloads -> {
                            _uiState.update {
                                it.copy(isSaving = false, lastSavedFileName = outcome.fileName)
                            }
                            _sideEffects.tryEmit(
                                SubtitleSideEffect.ShowMessage(
                                    "فایل در پوشه Downloads ذخیره شد: ${outcome.fileName}"
                                )
                            )
                        }
                        is SaveOutcome.RequiresSafDocumentPicker -> {
                            _uiState.update { it.copy(isSaving = false) }
                            _sideEffects.tryEmit(
                                SubtitleSideEffect.LaunchSafSave(
                                    suggestedFileName = outcome.suggestedFileName,
                                    mimeType = outcome.mimeType
                                )
                            )
                        }
                    }
                }
                .onFailure { error ->
                    _uiState.update { it.copy(isSaving = false) }
                    _sideEffects.tryEmit(
                        SubtitleSideEffect.ShowMessage(
                            error.message ?: "خطا در ذخیره‌سازی فایل زیرنویس."
                        )
                    )
                }
        }
    }

    fun saveSrtToCustomUri(context: Context, destinationUri: Uri) {
        val ready = _uiState.value.processingState as? ProcessingUiState.Ready ?: return
        val video = _uiState.value.selectedVideo
        val suggestedName = SrtFormatter.suggestSubtitleFileName(
            video?.displayName.orEmpty(),
            _uiState.value.exportFormat
        )

        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            SrtFileStorage.writeToUri(context.applicationContext, destinationUri, ready.rawSrt)
                .onSuccess {
                    _uiState.update {
                        it.copy(isSaving = false, lastSavedFileName = suggestedName)
                    }
                    _sideEffects.tryEmit(
                        SubtitleSideEffect.ShowMessage("فایل زیرنویس با موفقیت ذخیره شد.")
                    )
                }
                .onFailure { error ->
                    _uiState.update { it.copy(isSaving = false) }
                    _sideEffects.tryEmit(
                        SubtitleSideEffect.ShowMessage(
                            error.message ?: "ذخیره فایل ناموفق بود."
                        )
                    )
                }
        }
    }

    fun shareSrt(context: Context) {
        val currentState = _uiState.value
        val ready = currentState.processingState as? ProcessingUiState.Ready ?: return
        val video = currentState.selectedVideo ?: return
        if (ready.rawSrt.isBlank()) {
            _sideEffects.tryEmit(
                SubtitleSideEffect.ShowMessage("متن زیرنویس برای اشتراک‌گذاری خالی است.")
            )
            return
        }

        val format = currentState.exportFormat
        val fileName = SrtFormatter.suggestSubtitleFileName(video.displayName, format)
        viewModelScope.launch {
            SrtFileStorage.createShareableUri(context.applicationContext, fileName, ready.rawSrt)
                .onSuccess { shareUri ->
                    _sideEffects.tryEmit(
                        SubtitleSideEffect.LaunchShareSheet(
                            contentUri = shareUri,
                            fileName = fileName,
                            mimeType = format.mimeType
                        )
                    )
                }
                .onFailure { error ->
                    _sideEffects.tryEmit(
                        SubtitleSideEffect.ShowMessage(
                            error.message ?: "خطا در اشتراک‌گذاری فایل زیرنویس."
                        )
                    )
                }
        }
    }
}
