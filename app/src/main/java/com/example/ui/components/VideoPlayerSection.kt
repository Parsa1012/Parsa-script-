package com.example.ui.components

import android.net.Uri
import android.view.ViewGroup
import android.widget.FrameLayout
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.data.media.LiveDubbingSpeaker
import com.example.model.FailoverTrace
import com.example.model.LiveWatchMode
import com.example.model.SubtitleCue
import com.example.ui.viewmodel.SubtitleSideEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow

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
    currentTargetLanguage: String,
    lastFailoverTrace: FailoverTrace?,
    sideEffects: SharedFlow<SubtitleSideEffect>,
    onModeSelected: (LiveWatchMode, currentPositionMs: Long) -> Unit,
    onPositionTick: (positionMs: Long, isPlaying: Boolean) -> SubtitleCue?,
    onTranslateCues: (targetLanguage: String) -> Unit,
    onClearSubtitles: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var isDubSpeaking by remember { mutableStateOf(false) }

    val exoPlayer = remember {
        ExoPlayer.Builder(context).build()
    }

    val dubSpeaker = remember {
        LiveDubbingSpeaker(context) { speaking ->
            isDubSpeaking = speaking
        }
    }

    LaunchedEffect(currentTargetLanguage) {
        dubSpeaker.updateLanguage(currentTargetLanguage)
    }

    LaunchedEffect(videoUri) {
        dubSpeaker.stop()
        exoPlayer.setMediaItem(MediaItem.fromUri(videoUri))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = false
    }

    // Duck original video audio while TTS Persian dubbing is actively speaking.
    LaunchedEffect(liveWatchMode, isDubSpeaking) {
        exoPlayer.volume = when {
            liveWatchMode == LiveWatchMode.LIVE_DUB && isDubSpeaking -> 0.12f
            liveWatchMode == LiveWatchMode.LIVE_DUB -> 0.35f
            else -> 1.0f
        }
        if (liveWatchMode != LiveWatchMode.LIVE_DUB) {
            dubSpeaker.stop()
        }
    }

    // Handle ViewModel pause/resume commands for look-ahead chunk loading.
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

    DisposableEffect(Unit) {
        onDispose {
            dubSpeaker.release()
            exoPlayer.release()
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
                        androidx.compose.material3.TextButton(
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

            // Video viewport + Subtitle Overlay + Chunk Loading Overlay
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.Black)
                    .testTag("video_player_box")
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
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Live Subtitle / Dubbing Caption Overlay
                if (!activeSubtitleText.isNullOrBlank() && !isChunkBuffering) {
                    Surface(
                        color = Color(0xCC0B111C),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 16.dp, vertical = 38.dp)
                            .testTag("live_subtitle_overlay")
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = activeSubtitleText,
                                style = MaterialTheme.typography.titleSmall,
                                color = Color(0xFFFDE68A),
                                textAlign = TextAlign.Center
                            )
                            if (!activeEnglishText.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = activeEnglishText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFFE2E8F0),
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                }

                // Look-Ahead Buffering Overlay (pauses video -> loads next piece -> auto-plays)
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

            Spacer(modifier = Modifier.height(12.dp))

            // Mode switcher chips: Normal / Live Transcribe / Live Dubbing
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

                if (liveWatchMode != LiveWatchMode.NORMAL) {
                    FilterChip(
                        selected = false,
                        onClick = {
                            onModeSelected(LiveWatchMode.NORMAL, exoPlayer.currentPosition.coerceAtLeast(0L))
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

            // Colloquial Subtitle Translation Panel (Gemini 3.5 Flash)
            AnimatedVisibility(visible = hasCuesToTranslate) {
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
                    var selectedLanguage by remember(currentTargetLanguage) {
                        mutableStateOf(currentTargetLanguage)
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
