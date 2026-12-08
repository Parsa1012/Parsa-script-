package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.PlaceholderSubtitleAiRepository
import com.example.data.ai.SubtitleAiRepository
import com.example.data.srt.SaveOutcome
import com.example.data.srt.SrtFileStorage
import com.example.data.srt.SrtFormatter
import com.example.data.srt.VideoInspector
import com.example.model.PreviewMode
import com.example.model.ProcessingStage
import com.example.model.ProcessingUiState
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

sealed interface SubtitleSideEffect {
    data class ShowMessage(val message: String) : SubtitleSideEffect
    data class LaunchSafSave(val suggestedFileName: String) : SubtitleSideEffect
    data class LaunchShareSheet(val contentUri: Uri, val fileName: String) : SubtitleSideEffect
}

class SubtitleViewModel(
    private val aiRepository: SubtitleAiRepository = PlaceholderSubtitleAiRepository()
) : ViewModel() {

    private val _uiState = MutableStateFlow(SubtitleStudioUiState())
    val uiState: StateFlow<SubtitleStudioUiState> = _uiState.asStateFlow()

    private val _sideEffects = MutableSharedFlow<SubtitleSideEffect>(extraBufferCapacity = 4)
    val sideEffects: SharedFlow<SubtitleSideEffect> = _sideEffects.asSharedFlow()

    private var processingJob: Job? = null

    fun onVideoSelected(context: Context, uri: Uri) {
        processingJob?.cancel()
        viewModelScope.launch {
            VideoInspector.inspect(context.applicationContext, uri)
                .onSuccess { metadata ->
                    _uiState.update {
                        it.copy(
                            selectedVideo = metadata,
                            processingState = ProcessingUiState.Idle,
                            lastSavedFileName = null
                        )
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

    fun startProcessing() {
        val video = _uiState.value.selectedVideo
        if (video == null) {
            val msg = "لطفاً ابتدا یک فایل ویدیویی انگلیسی انتخاب کنید."
            _uiState.update { it.copy(processingState = ProcessingUiState.Error(msg)) }
            _sideEffects.tryEmit(SubtitleSideEffect.ShowMessage(msg))
            return
        }

        processingJob?.cancel()
        processingJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    processingState = ProcessingUiState.Processing(ProcessingStage.PREPARING_VIDEO),
                    lastSavedFileName = null
                )
            }

            try {
                val cuesResult = aiRepository.extractAndTranslate(video) { stage ->
                    _uiState.update {
                        it.copy(processingState = ProcessingUiState.Processing(stage))
                    }
                }

                cuesResult.onSuccess { cues ->
                    _uiState.update {
                        it.copy(
                            processingState = ProcessingUiState.Processing(
                                ProcessingStage.BUILDING_SRT
                            )
                        )
                    }

                    val rawSrt = SrtFormatter.formatCuesToSrt(cues)
                    if (rawSrt.isBlank()) {
                        _uiState.update {
                            it.copy(
                                processingState = ProcessingUiState.Error(
                                    "خروجی زیرنویس خالی است. لطفاً ویدیوی دیگری را امتحان کنید."
                                )
                            )
                        }
                    } else {
                        _uiState.update {
                            it.copy(
                                processingState = ProcessingUiState.Ready(
                                    cues = cues,
                                    rawSrt = rawSrt,
                                    isSamplePlaceholder = !aiRepository.isLiveCloudEnabled
                                )
                            )
                        }
                    }
                }.onFailure { error ->
                    val msg = error.message ?: "خطا در ارتباط با سرویس پردازش زیرنویس."
                    _uiState.update { it.copy(processingState = ProcessingUiState.Error(msg)) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "خطای غیرمنتظره در پردازش ویدیو."
                _uiState.update { it.copy(processingState = ProcessingUiState.Error(msg)) }
            }
        }
    }

    fun cancelProcessing() {
        processingJob?.cancel()
        processingJob = null
        _uiState.update { it.copy(processingState = ProcessingUiState.Idle) }
    }

    fun setPreviewMode(mode: PreviewMode) {
        _uiState.update { it.copy(previewMode = mode) }
    }

    fun updateCuePersianText(cueIndex: Int, newPersianText: String) {
        val current = _uiState.value.processingState
        if (current !is ProcessingUiState.Ready) return

        val updatedCues = current.cues.map { cue ->
            if (cue.index == cueIndex) cue.copy(persianText = newPersianText) else cue
        }
        val rebuiltSrt = SrtFormatter.formatCuesToSrt(updatedCues)
        _uiState.update {
            it.copy(
                processingState = current.copy(
                    cues = updatedCues,
                    rawSrt = rebuiltSrt
                )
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

        val suggestedName = SrtFormatter.suggestSrtFileName(video.displayName)
        viewModelScope.launch {
            _uiState.update { it.copy(isSaving = true) }
            SrtFileStorage.saveToDownloads(context.applicationContext, suggestedName, ready.rawSrt)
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
                                SubtitleSideEffect.LaunchSafSave(outcome.suggestedFileName)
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
        val suggestedName = SrtFormatter.suggestSrtFileName(video?.displayName.orEmpty())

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

        val fileName = SrtFormatter.suggestSrtFileName(video.displayName)
        viewModelScope.launch {
            SrtFileStorage.createShareableUri(context.applicationContext, fileName, ready.rawSrt)
                .onSuccess { shareUri ->
                    _sideEffects.tryEmit(SubtitleSideEffect.LaunchShareSheet(shareUri, fileName))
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
