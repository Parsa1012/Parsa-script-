package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MergeType
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.srt.SrtFormatter
import com.example.model.PreviewMode
import com.example.model.SubtitleCue
import com.example.model.SubtitleExportFormat
import com.example.ui.theme.SrtRawCodeTextStyle
import com.example.ui.theme.SrtTimestampTextStyle

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubtitlePreviewSection(
    cues: List<SubtitleCue>,
    rawSrt: String,
    suggestedOutputFileName: String,
    activeCueIndex: Int?,
    previewMode: PreviewMode,
    exportFormat: SubtitleExportFormat,
    searchQuery: String,
    totalTimeShiftMs: Long,
    currentPlaybackMs: Long,
    onSearchQueryChange: (String) -> Unit,
    onPreviewModeChange: (PreviewMode) -> Unit,
    onExportFormatChange: (SubtitleExportFormat) -> Unit,
    onEditCueText: (cueIndex: Int, newText: String) -> Unit,
    onDeleteCue: (cueIndex: Int) -> Unit,
    onMergeCueWithNext: (cueIndex: Int) -> Unit,
    onShiftAllCues: (deltaMs: Long) -> Unit,
    onResetTimeShift: () -> Unit,
    onShiftSingleCue: (cueIndex: Int, startDeltaMs: Long, endDeltaMs: Long) -> Unit,
    onAlignSingleCueToCurrentTime: (cueIndex: Int) -> Unit,
    onAlignAllCuesToCueAtCurrentTime: (cueIndex: Int) -> Unit,
    onSeekToMs: (Long) -> Unit,
    onCopyRawSrt: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showTimeSyncPanel by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("subtitle_preview_section")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${stringResource(R.string.preview_title)} (${cues.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = suggestedOutputFileName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            TextButton(
                onClick = onCopyRawSrt,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("copy_srt_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = stringResource(R.string.copy_srt),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.copy_srt))
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Export Format + Preview Mode + Time-Shift Panel Toggle
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SubtitleExportFormat.entries.forEach { format ->
                FilterChip(
                    selected = exportFormat == format,
                    onClick = { onExportFormatChange(format) },
                    label = { Text(format.labelFa) },
                    modifier = Modifier.heightIn(min = 44.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                )
            }

            FilterChip(
                selected = previewMode == PreviewMode.CARDS,
                onClick = { onPreviewModeChange(PreviewMode.CARDS) },
                label = { Text(stringResource(R.string.preview_mode_cards)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.ViewAgenda,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .testTag("preview_cards_chip"),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )

            FilterChip(
                selected = previewMode == PreviewMode.RAW_SRT,
                onClick = { onPreviewModeChange(PreviewMode.RAW_SRT) },
                label = { Text(stringResource(R.string.preview_mode_raw)) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Code,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .testTag("preview_raw_chip"),
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )

            FilterChip(
                selected = showTimeSyncPanel || totalTimeShiftMs != 0L,
                onClick = { showTimeSyncPanel = !showTimeSyncPanel },
                label = {
                    Text(
                        if (totalTimeShiftMs != 0L) {
                            "جابه جایی (${SrtFormatter.formatOffsetReadable(totalTimeShiftMs)})"
                        } else {
                            "جابه جایی زمانی"
                        }
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.AccessTime,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .testTag("toggle_time_sync_chip")
            )
        }

        // Dedicated Subtitle Time-Shift / Sync Panel
        AnimatedVisibility(visible = showTimeSyncPanel) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
                    .testTag("time_sync_panel")
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "تنظیم و جابه‌جایی زمان‌بندی کل زیرنویس‌ها",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = "تغییر اعمال‌شده: ${SrtFormatter.formatOffsetReadable(totalTimeShiftMs)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                        if (totalTimeShiftMs != 0L) {
                            TextButton(
                                onClick = onResetTimeShift,
                                modifier = Modifier.heightIn(min = 44.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.RestartAlt,
                                    contentDescription = "بازگردانی زمان",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("بازگشت")
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val steps = listOf(
                            -5_000L to "-5ث",
                            -1_000L to "-1ث",
                            -500L to "-0.5ث",
                            500L to "+0.5ث",
                            1_000L to "+1ث",
                            5_000L to "+5ث"
                        )
                        steps.forEach { (delta, label) ->
                            OutlinedButton(
                                onClick = { onShiftAllCues(delta) },
                                modifier = Modifier.heightIn(min = 44.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(label, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        when (previewMode) {
            PreviewMode.CARDS -> {
                if (cues.size > 3 || searchQuery.isNotEmpty()) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = onSearchQueryChange,
                        placeholder = { Text("جستجو در دیالوگ‌ها یا #شماره...") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = "جستجو"
                            )
                        },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { onSearchQueryChange("") }) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "پاک کردن جستجو"
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .testTag("subtitle_search_input"),
                        shape = RoundedCornerShape(12.dp)
                    )
                }

                val filteredCues = remember(cues, searchQuery) {
                    val q = searchQuery.trim().lowercase()
                    if (q.isEmpty()) {
                        cues
                    } else {
                        cues.filter { cue ->
                            cue.persianText.lowercase().contains(q) ||
                                cue.englishText.lowercase().contains(q) ||
                                "#${cue.index}".contains(q)
                        }
                    }
                }

                if (filteredCues.isEmpty()) {
                    Text(
                        text = "قطعه‌ای مطابق جستجو پیدا نشد.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        filteredCues.forEach { cue ->
                            val originalPos = cues.indexOfFirst { it.index == cue.index }
                            key(cue.index, cue.startTimeMs) {
                                SubtitleCueCard(
                                    cue = cue,
                                    isActive = cue.index == activeCueIndex,
                                    canMergeWithNext = originalPos in 0 until cues.lastIndex,
                                    currentPlaybackMs = currentPlaybackMs,
                                    onSaveEdit = { updated -> onEditCueText(cue.index, updated) },
                                    onShiftSingle = { startDelta, endDelta ->
                                        onShiftSingleCue(cue.index, startDelta, endDelta)
                                    },
                                    onAlignSingleToCurrent = {
                                        onAlignSingleCueToCurrentTime(cue.index)
                                    },
                                    onAlignAllToCurrent = {
                                        onAlignAllCuesToCueAtCurrentTime(cue.index)
                                    },
                                    onDelete = { onDeleteCue(cue.index) },
                                    onMergeNext = { onMergeCueWithNext(cue.index) },
                                    onSeekTo = { onSeekToMs(cue.startTimeMs) }
                                )
                            }
                        }
                    }
                }
            }
            PreviewMode.RAW_SRT -> {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("raw_srt_code_view"),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = rawSrt,
                            style = SrtRawCodeTextStyle,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SubtitleCueCard(
    cue: SubtitleCue,
    isActive: Boolean,
    canMergeWithNext: Boolean,
    currentPlaybackMs: Long,
    onSaveEdit: (String) -> Unit,
    onShiftSingle: (startDeltaMs: Long, endDeltaMs: Long) -> Unit,
    onAlignSingleToCurrent: () -> Unit,
    onAlignAllToCurrent: () -> Unit,
    onDelete: () -> Unit,
    onMergeNext: () -> Unit,
    onSeekTo: () -> Unit
) {
    var isEditing by remember(cue.index, cue.startTimeMs) { mutableStateOf(false) }
    var draftText by remember(cue.index, cue.persianText) { mutableStateOf(cue.persianText) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isActive) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
            } else {
                MaterialTheme.colorScheme.surface
            }
        ),
        border = BorderStroke(
            width = if (isActive) 1.6.dp else 1.dp,
            color = if (isActive) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            }
        )
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onSeekTo)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PlayArrow,
                                contentDescription = "پرش به این زمان",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "#${cue.index}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = "${SrtFormatter.formatTimestamp(cue.startTimeMs)} --> ${SrtFormatter.formatTimestamp(cue.endTimeMs)}",
                            style = SrtTimestampTextStyle,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (canMergeWithNext && !isEditing) {
                        IconButton(
                            onClick = onMergeNext,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.MergeType,
                                contentDescription = "ادغام با قطعه بعدی",
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            if (isEditing) {
                                onSaveEdit(draftText)
                                isEditing = false
                            } else {
                                draftText = cue.persianText
                                isEditing = true
                            }
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = if (isEditing) Icons.Filled.Check else Icons.Filled.Edit,
                            contentDescription = stringResource(R.string.edit_cue_label),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (!isEditing) {
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "حذف قطعه",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            if (cue.englishText.isNotBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = cue.englishText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (isEditing) {
                OutlinedTextField(
                    value = draftText,
                    onValueChange = { draftText = it },
                    label = { Text(stringResource(R.string.edit_cue_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                )

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "جابه‌جایی زمانی این زیرنویس:",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { onShiftSingle(-500L, -500L) },
                        modifier = Modifier.heightIn(min = 42.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("-0.5ث")
                    }
                    OutlinedButton(
                        onClick = { onShiftSingle(500L, 500L) },
                        modifier = Modifier.heightIn(min = 42.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("+0.5ث")
                    }
                    OutlinedButton(
                        onClick = onAlignSingleToCurrent,
                        modifier = Modifier.heightIn(min = 42.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MyLocation,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("این دیالوگ = ${SrtFormatter.formatDurationReadable(currentPlaybackMs)}")
                    }
                    OutlinedButton(
                        onClick = onAlignAllToCurrent,
                        modifier = Modifier.heightIn(min = 42.dp),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Sync,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("هم‌گام کل زیرنویس‌ها با این لحظه")
                    }
                }
            } else {
                Text(
                    text = cue.persianText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
