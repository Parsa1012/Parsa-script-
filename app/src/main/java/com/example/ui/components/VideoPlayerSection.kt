package com.example.ui.components

import android.app.Activity
import android.content.pm.ActivityInfo
import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.data.media.LiveDubbingSpeaker
import com.example.model.AiSettingsState
import com.example.model.FailoverTrace
import com.example.model.LiveWatchMode
import com.example.model.SubtitleCue
import com.example.ui.viewmodel.SubtitleSideEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import java.util.Locale

@kotlin.OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerSection(
    videoUri: Uri,
    liveWatchMode: LiveWatchMode,
    isChunkBuffering: Boolean,
    bufferingMessage: String?,
    activeSubtitleText: String?,
    activeEnglishText: String?,
    bufferedChunkCount: Int,
    hasCuesToTranslate: Boolean,
    isTranslatingCues: Boolean,
    aiSettings: AiSettingsState,
    lastFailoverTrace: FailoverTrace?,
    sideEffects: SharedFlow<SubtitleSideEffect>,
    onModeSelected: (LiveWatchMode, currentPositionMs: Long) -> Unit,
    onPositionTick: (positionMs: Long, isPlaying: Boolean) -> SubtitleCue?,
    onTranslateCues: (targetLanguage: String) -> Unit,
    onClearSubtitles: () -> Unit,
    onUpdateSubtitleAppearance: (fontSizeSp: Float, showBilingual: Boolean) -> Unit,
    onUpdateDubbingSettings: (speechRate: Float, originalVolumeDuck: Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var isDubSpeaking by remember { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var isLandscapeForced by remember { mutableStateOf(false) }
    var showAppearanceControls by remember { mutableStateOf(false) }
    var showTranslatePanel by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }

    val exoPlayer = remember {
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        ExoPlayer.Builder(context)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    val dubSpeaker = remember {
        LiveDubbingSpeaker(context) { speaking ->
            isDubSpeaking = speaking
        }
    }

    LaunchedEffect(aiSettings.targetLanguage) {
        dubSpeaker.updateLanguage(aiSettings.targetLanguage)
    }

    LaunchedEffect(aiSettings.dubSpeechRate) {
        dubSpeaker.updateSpeechRate(aiSettings.dubSpeechRate)
    }

    LaunchedEffect(playbackSpeed) {
        exoPlayer.setPlaybackSpeed(playbackSpeed)
    }

    LaunchedEffect(videoUri) {
        dubSpeaker.stop()
        exoPlayer.setMediaItem(MediaItem.fromUri(videoUri))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = false
    }

    // Duck original video audio while TTS Persian dubbing is actively speaking.
    LaunchedEffect(liveWatchMode, isDubSpeaking, aiSettings.dubOriginalVolumeDuck) {
        exoPlayer.volume = when {
            liveWatchMode == LiveWatchMode.LIVE_DUB && isDubSpeaking -> aiSettings.dubOriginalVolumeDuck
            liveWatchMode == LiveWatchMode.LIVE_DUB -> (aiSettings.dubOriginalVolumeDuck + 0.25f).coerceAtMost(0.55f)
            else -> 1.0f
        }
        if (liveWatchMode != LiveWatchMode.LIVE_DUB) {
            dubSpeaker.stop()
        }
    }

    // Handle ViewModel pause/resume/seek commands.
    LaunchedEffect(Unit) {
        sideEffects.collect { effect ->
            when (effect) {
                SubtitleSideEffect.PauseVideo -> {
                    exoPlayer.pause()
                    dubSpeaker.stop()
                }
                SubtitleSideEffect.ResumeVideo -> {
                    exoPlayer.play()
                }
                is SubtitleSideEffect.SeekVideoTo -> {
                    dubSpeaker.stop()
                    exoPlayer.seekTo(effect.positionMs)
                }
                else -> Unit
            }
        }
    }

    // Playback position sync loop (~250ms) driving look-ahead buffering, subtitles, and dubbing.
    LaunchedEffect(videoUri, liveWatchMode) {
        while (true) {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val playing = exoPlayer.isPlaying
            val activeCue = onPositionTick(pos, playing)
            if (liveWatchMode == LiveWatchMode.LIVE_DUB && playing && activeCue != null) {
                dubSpeaker.speakCueIfNew(activeCue)
            } else if (!playing) {
                dubSpeaker.resetLastCue()
            }
            delay(250L)
        }
    }

    // Pause player and dubbing cleanly when app goes to background or screen locks.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer.pause()
                dubSpeaker.stop()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Restore screen orientation when exiting fullscreen.
    DisposableEffect(isFullscreen, isLandscapeForced) {
        val activity = context as? Activity
        if (isFullscreen && isLandscapeForced) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        onDispose {
            if (!isFullscreen) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            (context as? Activity)?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            dubSpeaker.release()
            exoPlayer.release()
        }
    }

    if (isFullscreen) {
        Dialog(
            onDismissRequest = {
                isLandscapeForced = false
                isFullscreen = false
            },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            BackHandler {
                isLandscapeForced = false
                isFullscreen = false
            }
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .safeDrawingPadding(),
                color = Color.Black
            ) {
                VideoViewportBox(
                    exoPlayer = exoPlayer,
                    isFullscreen = true,
                    isLandscapeForced = isLandscapeForced,
                    isChunkBuffering = isChunkBuffering,
                    bufferingMessage = bufferingMessage,
                    activeSubtitleText = activeSubtitleText,
                    activeEnglishText = activeEnglishText,
                    subtitleFontSizeSp = aiSettings.subtitleFontSizeSp + 2f,
                    showBilingualOverlay = aiSettings.showBilingualOverlay,
                    onToggleFullscreen = {
                        isLandscapeForced = false
                        isFullscreen = false
                    },
                    onToggleOrientation = { isLandscapeForced = !isLandscapeForced },
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "تماشای آنلاین با زیرنویس و دوبله هوشمند",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                if (bufferedChunkCount > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(50.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "$bufferedChunkCount قطعه آماده",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        TextButton(
                            onClick = onClearSubtitles,
                            modifier = Modifier.heightIn(min = 40.dp)
                        ) {
                            Text(
                                text = "پاک کردن",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (!isFullscreen) {
                VideoViewportBox(
                    exoPlayer = exoPlayer,
                    isFullscreen = false,
                    isLandscapeForced = false,
                    isChunkBuffering = isChunkBuffering,
                    bufferingMessage = bufferingMessage,
                    activeSubtitleText = activeSubtitleText,
                    activeEnglishText = activeEnglishText,
                    subtitleFontSizeSp = aiSettings.subtitleFontSizeSp,
                    showBilingualOverlay = aiSettings.showBilingualOverlay,
                    onToggleFullscreen = { isFullscreen = true },
                    onToggleOrientation = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(14.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "در حال پخش تمام‌صفحه...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = liveWatchMode == LiveWatchMode.LIVE_TRANSCRIBE,
                    onClick = {
                        onModeSelected(
                            if (liveWatchMode == LiveWatchMode.LIVE_TRANSCRIBE) {
                                LiveWatchMode.NORMAL
                            } else {
                                LiveWatchMode.LIVE_TRANSCRIBE
                            },
                            exoPlayer.currentPosition.coerceAtLeast(0L)
                        )
                    },
                    label = { Text("زیرنویس هم‌زمان") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Subtitles,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("live_transcribe_chip"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                )

                FilterChip(
                    selected = liveWatchMode == LiveWatchMode.LIVE_DUB,
                    onClick = {
                        onModeSelected(
                            if (liveWatchMode == LiveWatchMode.LIVE_DUB) {
                                LiveWatchMode.NORMAL
                            } else {
                                LiveWatchMode.LIVE_DUB
                            },
                            exoPlayer.currentPosition.coerceAtLeast(0L)
                        )
                    },
                    label = { Text("دوبله زنده (تکه به تکه)") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.RecordVoiceOver,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("live_dub_chip"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                )

                FilterChip(
                    selected = showAppearanceControls,
                    onClick = { showAppearanceControls = !showAppearanceControls },
                    label = { Text("ظاهر و صدا") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Tune,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("player_appearance_chip")
                )

                if (hasCuesToTranslate) {
                    FilterChip(
                        selected = showTranslatePanel || isTranslatingCues,
                        onClick = { showTranslatePanel = !showTranslatePanel },
                        label = { Text("ترجمه عامیانه") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Translate,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("toggle_translate_panel_chip")
                    )
                }

                if (liveWatchMode != LiveWatchMode.NORMAL) {
                    FilterChip(
                        selected = false,
                        onClick = {
                            onModeSelected(
                                LiveWatchMode.NORMAL,
                                exoPlayer.currentPosition.coerceAtLeast(0L)
                            )
                        },
                        label = { Text("پخش عادی") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.PlayCircle,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }

            // Collapsible Subtitle Appearance & Dubbing Audio Controls
            AnimatedVisibility(visible = showAppearanceControls) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            text = "اندازه فونت زیرنویس: ${aiSettings.subtitleFontSizeSp.toInt()} sp",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Slider(
                            value = aiSettings.subtitleFontSizeSp,
                            onValueChange = { newSize ->
                                onUpdateSubtitleAppearance(newSize, aiSettings.showBilingualOverlay)
                            },
                            valueRange = 12f..24f
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "نمایش هم‌زمان متن انگلیسی زیر زیرنویس فارسی",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(
                                checked = aiSettings.showBilingualOverlay,
                                onCheckedChange = { bilingual ->
                                    onUpdateSubtitleAppearance(aiSettings.subtitleFontSizeSp, bilingual)
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = String.format(
                                Locale.US,
                                "سرعت گوینده دوبله: %.2fx",
                                aiSettings.dubSpeechRate
                            ),
                            style = MaterialTheme.typography.labelLarge
                        )
                        Slider(
                            value = aiSettings.dubSpeechRate,
                            onValueChange = { rate ->
                                onUpdateDubbingSettings(rate, aiSettings.dubOriginalVolumeDuck)
                            },
                            valueRange = 0.8f..1.5f
                        )

                        Text(
                            text = "شدت صدای اصلی فیلم هنگام دوبله: ${(aiSettings.dubOriginalVolumeDuck * 100).toInt()}٪",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Slider(
                            value = aiSettings.dubOriginalVolumeDuck,
                            onValueChange = { duck ->
                                onUpdateDubbingSettings(aiSettings.dubSpeechRate, duck)
                            },
                            valueRange = 0f..0.5f
                        )

                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "سرعت پخش ویدیو:",
                            style = MaterialTheme.typography.labelLarge
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(0.75f, 1.0f, 1.25f, 1.5f).forEach { speedOption ->
                                FilterChip(
                                    selected = playbackSpeed == speedOption,
                                    onClick = { playbackSpeed = speedOption },
                                    label = { Text("${speedOption}x") },
                                    modifier = Modifier.heightIn(min = 44.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (lastFailoverTrace != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        val traceText = buildString {
                            append("مدل فعال: ${lastFailoverTrace.modelUsed} • ${lastFailoverTrace.keyLabel}")
                            lastFailoverTrace.switchedInfo?.let { append(" ($it)") }
                        }
                        Text(
                            text = traceText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Collapsible Colloquial Subtitle Translation Panel (Gemini 3.5 Flash)
            AnimatedVisibility(visible = hasCuesToTranslate && (showTranslatePanel || isTranslatingCues)) {
                Column(modifier = Modifier.padding(top = 12.dp)) {
                    val languagePresets = remember {
                        listOf(
                            "فارسی عامیانه (روان با اصطلاحات ایرانی)",
                            "فارسی رسمی و کتابی",
                            "فارسی طنز و محاوره‌ای",
                            "عربی",
                            "ترکی استانبولی",
                            "فرانسوی",
                            "اسپانیایی"
                        )
                    }
                    var expanded by remember { mutableStateOf(false) }
                    var selectedLanguage by remember(aiSettings.targetLanguage) {
                        mutableStateOf(aiSettings.targetLanguage)
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f),
                        border = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                        )
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(
                                text = "ترجمه روان و اصطلاحی زیرنویس‌ها (جایگزین دوبله یا ترجمه مجدد)",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(8.dp))

                            ExposedDropdownMenuBox(
                                expanded = expanded,
                                onExpandedChange = { expanded = !expanded }
                            ) {
                                OutlinedTextField(
                                    value = selectedLanguage,
                                    onValueChange = { selectedLanguage = it },
                                    label = { Text("زبان و لحن مقصد") },
                                    trailingIcon = {
                                        ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .menuAnchor(MenuAnchorType.PrimaryEditable),
                                    shape = RoundedCornerShape(12.dp),
                                    singleLine = true
                                )
                                ExposedDropdownMenu(
                                    expanded = expanded,
                                    onDismissRequest = { expanded = false }
                                ) {
                                    languagePresets.forEach { preset ->
                                        DropdownMenuItem(
                                            text = { Text(preset) },
                                            onClick = {
                                                selectedLanguage = preset
                                                expanded = false
                                            }
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            FilledTonalButton(
                                onClick = { onTranslateCues(selectedLanguage) },
                                enabled = !isTranslatingCues,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("colloquial_translate_button"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) {
                                if (isTranslatingCues) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Filled.Translate,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("ترجمه روان و عامیانه متن‌های استخراج‌شده")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoViewportBox(
    exoPlayer: ExoPlayer,
    isFullscreen: Boolean,
    isLandscapeForced: Boolean,
    isChunkBuffering: Boolean,
    bufferingMessage: String?,
    activeSubtitleText: String?,
    activeEnglishText: String?,
    subtitleFontSizeSp: Float,
    showBilingualOverlay: Boolean,
    onToggleFullscreen: () -> Unit,
    onToggleOrientation: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(Color.Black)
            .testTag(if (isFullscreen) "fullscreen_player_box" else "video_player_box")
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                        keepScreenOn = true
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                },
                onRelease = { view ->
                    view.player = null
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (isFullscreen) {
                FilledTonalIconButton(
                    onClick = onToggleOrientation,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("toggle_landscape_button"),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = if (isLandscapeForced) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            Color(0x990B111C)
                        },
                        contentColor = if (isLandscapeForced) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            Color.White
                        }
                    )
                ) {
                    Icon(
                        imageVector = Icons.Filled.ScreenRotation,
                        contentDescription = "چرخش افقی / عمودی"
                    )
                }
            }

            // Fullscreen toggle button
            FilledTonalIconButton(
                onClick = onToggleFullscreen,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("toggle_fullscreen_button"),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = Color(0x990B111C),
                    contentColor = Color.White
                )
            ) {
                Icon(
                    imageVector = if (isFullscreen) {
                        Icons.Filled.FullscreenExit
                    } else {
                        Icons.Filled.Fullscreen
                    },
                    contentDescription = if (isFullscreen) "خروج از تمام‌صفحه" else "نمایش تمام‌صفحه"
                )
            }
        }

        // Live Subtitle / Dubbing Caption Overlay
        if (!activeSubtitleText.isNullOrBlank() && !isChunkBuffering) {
            Surface(
                color = Color(0xCC0B111C),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = if (isFullscreen) 64.dp else 44.dp)
                    .testTag("live_subtitle_overlay")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = activeSubtitleText,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = subtitleFontSizeSp.sp,
                            lineHeight = (subtitleFontSizeSp + 8f).sp
                        ),
                        color = Color(0xFFFDE68A),
                        textAlign = TextAlign.Center
                    )
                    if (showBilingualOverlay && !activeEnglishText.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = activeEnglishText,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = (subtitleFontSizeSp - 3f).coerceAtLeast(10f).sp
                                ),
                                color = Color(0xFFE2E8F0),
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }

        // Look-Ahead Buffering Overlay
        if (isChunkBuffering) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xBB0B111C))
                    .testTag("chunk_buffering_overlay"),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(16.dp)
                ) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        strokeWidth = 3.dp
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = bufferingMessage ?: "در حال پردازش قطعه پیش رو...",
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "ویدیو پس از آماده شدن این قطعه خودکار پخش می‌شود",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFCBD5E1),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}
