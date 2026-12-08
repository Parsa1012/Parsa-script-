package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.R
import com.example.data.srt.SrtFormatter
import com.example.model.ProcessingUiState
import com.example.ui.components.AiSettingsModal
import com.example.ui.components.HeroStudioBanner
import com.example.ui.components.ProcessingPipelineCard
import com.example.ui.components.SubtitlePreviewSection
import com.example.ui.components.VideoPickerCard
import com.example.ui.components.VideoPlayerSection
import com.example.ui.viewmodel.SubtitleSideEffect
import com.example.ui.viewmodel.SubtitleViewModel
import kotlinx.coroutines.launch

@Composable
fun SubtitleStudioScreen(
    viewModel: SubtitleViewModel = viewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri ->
            uri?.let { viewModel.onVideoSelected(context, it) }
        }
    )

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            uri?.let { viewModel.onVideoSelected(context, it) }
        }
    )

    val safSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
        onResult = { uri ->
            uri?.let { viewModel.saveSrtToCustomUri(context, it) }
        }
    )

    LaunchedEffect(Unit) {
        viewModel.sideEffects.collect { effect ->
            when (effect) {
                is SubtitleSideEffect.ShowMessage -> {
                    snackbarHostState.showSnackbar(effect.message)
                }
                is SubtitleSideEffect.LaunchSafSave -> {
                    safSaveLauncher.launch(effect.suggestedFileName)
                }
                is SubtitleSideEffect.LaunchShareSheet -> {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = effect.mimeType
                        putExtra(Intent.EXTRA_STREAM, effect.contentUri)
                        putExtra(Intent.EXTRA_SUBJECT, effect.fileName)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    try {
                        context.startActivity(
                            Intent.createChooser(shareIntent, "اشتراک‌گذاری فایل زیرنویس")
                        )
                    } catch (_: Exception) {
                        snackbarHostState.showSnackbar("برنامه‌ای برای اشتراک‌گذاری یافت نشد.")
                    }
                }
                SubtitleSideEffect.PauseVideo,
                SubtitleSideEffect.ResumeVideo,
                is SubtitleSideEffect.SeekVideoTo -> Unit
            }
        }
    }

    val readyState = uiState.processingState as? ProcessingUiState.Ready
    val isProcessing = uiState.processingState is ProcessingUiState.Processing
    val activeKeyCount = uiState.aiSettings.apiKeys.count { it.enabled && it.key.isNotBlank() }

    if (uiState.showSettingsDialog) {
        AiSettingsModal(
            settings = uiState.aiSettings,
            isTestingConnection = uiState.isTestingConnection,
            connectionTestResult = uiState.connectionTestResult,
            onDismiss = viewModel::closeSettings,
            onAddApiKey = viewModel::addApiKey,
            onRemoveApiKey = viewModel::removeApiKey,
            onToggleApiKey = viewModel::toggleApiKey,
            onMoveApiKey = viewModel::moveApiKey,
            onResetKeyCooldowns = viewModel::resetKeyCooldowns,
            onUpdateModelsForTask = viewModel::updateModelsForTask,
            onToggleAutoFailover = viewModel::setAutoFailover,
            onChunkDurationChange = viewModel::setChunkDurationSeconds,
            onTestConnection = viewModel::testAiConnection
        )
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                AnimatedVisibility(visible = readyState != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 6.dp,
                        shadowElevation = 8.dp
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 640.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Button(
                                    onClick = { viewModel.saveSrtToDownloads(context) },
                                    enabled = !uiState.isSaving,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 50.dp)
                                        .testTag("save_srt_button"),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    )
                                ) {
                                    if (uiState.isSaving) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Filled.Download,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(text = "ذخیره .${uiState.exportFormat.extension.substringAfterLast('.')}")
                                }

                                FilledTonalButton(
                                    onClick = { viewModel.shareSrt(context) },
                                    enabled = !uiState.isSaving,
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 50.dp)
                                        .testTag("share_srt_button"),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Share,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(text = stringResource(R.string.share_srt_button))
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 640.dp),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    item(key = "hero_banner") {
                        HeroStudioBanner(
                            activeApiKeysCount = activeKeyCount,
                            onOpenSettings = viewModel::openSettings
                        )
                    }

                    if (activeKeyCount == 0) {
                        item(key = "missing_key_banner") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Key,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Text(
                                        text = "برای اتصال به مدل‌های Google AI (ترنسکرایب، دوبله زنده و ترجمه روان)، حداقل یک کلید API در تنظیمات ثبت کنید.",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    TextButton(
                                        onClick = viewModel::openSettings,
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Text("تنظیمات")
                                    }
                                }
                            }
                        }
                    }

                    item(key = "video_picker") {
                        VideoPickerCard(
                            selectedVideo = uiState.selectedVideo,
                            isProcessing = isProcessing,
                            onPickFromGallery = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.VideoOnly
                                    )
                                )
                            },
                            onPickFromFiles = {
                                documentPickerLauncher.launch(arrayOf("video/*"))
                            }
                        )
                    }

                    uiState.selectedVideo?.let { video ->
                        item(key = "video_player_${video.uri}") {
                            VideoPlayerSection(
                                videoUri = video.uri,
                                liveWatchMode = uiState.liveWatchMode,
                                isChunkBuffering = uiState.isChunkBuffering,
                                bufferingMessage = uiState.bufferingMessage,
                                activeSubtitleText = uiState.activeSubtitleText,
                                activeEnglishText = uiState.activeEnglishText,
                                bufferedChunkCount = uiState.bufferedChunkIndices.size,
                                hasCuesToTranslate = uiState.liveCues.isNotEmpty() ||
                                    (readyState?.cues?.isNotEmpty() == true),
                                isTranslatingCues = uiState.isTranslatingCues,
                                aiSettings = uiState.aiSettings,
                                lastFailoverTrace = uiState.lastFailoverTrace,
                                sideEffects = viewModel.sideEffects,
                                onModeSelected = viewModel::setLiveWatchMode,
                                onPositionTick = viewModel::onPlayerPositionTick,
                                onTranslateCues = viewModel::translateTranscribedSubtitlesToTargetLanguage,
                                onClearSubtitles = viewModel::clearBufferedSubtitles,
                                onUpdateSubtitleAppearance = viewModel::setSubtitleAppearance,
                                onUpdateDubbingSettings = viewModel::setDubbingAudioSettings
                            )
                        }
                    }

                    item(key = "processing_pipeline") {
                        ProcessingPipelineCard(
                            hasVideoSelected = uiState.selectedVideo != null,
                            processingState = uiState.processingState,
                            batchProgressText = uiState.batchProgressText,
                            onStartProcessing = { viewModel.startFullFileProcessing() },
                            onCancelProcessing = { viewModel.cancelProcessing() }
                        )
                    }

                    if (readyState != null) {
                        val suggestedName = SrtFormatter.suggestSubtitleFileName(
                            uiState.selectedVideo?.displayName.orEmpty(),
                            uiState.exportFormat
                        )
                        item(key = "subtitle_preview") {
                            SubtitlePreviewSection(
                                cues = readyState.cues,
                                rawSrt = readyState.rawSrt,
                                suggestedOutputFileName = suggestedName,
                                activeCueIndex = uiState.activeCueIndex,
                                previewMode = uiState.previewMode,
                                exportFormat = uiState.exportFormat,
                                searchQuery = uiState.subtitleSearchQuery,
                                onSearchQueryChange = viewModel::setSubtitleSearchQuery,
                                onPreviewModeChange = viewModel::setPreviewMode,
                                onExportFormatChange = viewModel::setExportFormat,
                                onEditCueText = viewModel::updateCuePersianText,
                                onDeleteCue = viewModel::deleteCue,
                                onMergeCueWithNext = viewModel::mergeCueWithNext,
                                onShiftCues = viewModel::shiftAllCues,
                                onSeekToMs = viewModel::seekToCue,
                                onCopyRawSrt = {
                                    copyToClipboard(context, readyState.rawSrt)
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.copied_srt_message)
                                        )
                                    }
                                }
                            )
                        }
                    }

                    item(key = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(12.dp))
                    }
                }
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val clip = ClipData.newPlainText("Persian Subtitles", text)
    clipboard?.setPrimaryClip(clip)
}
