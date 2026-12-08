package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.NetworkCheck
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.settings.AiSettingsStore
import com.example.model.AiSettingsState
import com.example.model.AiTaskType
import com.example.model.ApiKeyEntry
import com.example.model.ApiKeyStatus
import kotlin.math.roundToInt

@Composable
fun AiSettingsModal(
    settings: AiSettingsState,
    isTestingConnection: Boolean,
    connectionTestResult: String?,
    onDismiss: () -> Unit,
    onAddApiKey: (label: String, key: String) -> Unit,
    onRemoveApiKey: (id: String) -> Unit,
    onToggleApiKey: (id: String, enabled: Boolean) -> Unit,
    onMoveApiKey: (id: String, direction: Int) -> Unit,
    onResetKeyCooldowns: () -> Unit,
    onUpdateModelsForTask: (task: AiTaskType, models: List<String>) -> Unit,
    onToggleAutoFailover: (Boolean) -> Unit,
    onChunkDurationChange: (Int) -> Unit,
    onTestConnection: () -> Unit
) {
    var newKeyLabel by remember { mutableStateOf("") }
    var newKeyValue by remember { mutableStateOf("") }
    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val hasAnyKeyInCooldown = settings.apiKeys.any { it.isInCooldown(nowEpochMs) }
    LaunchedEffect(hasAnyKeyInCooldown, settings.apiKeys) {
        if (hasAnyKeyInCooldown) {
            while (true) {
                nowEpochMs = System.currentTimeMillis()
                if (settings.apiKeys.none { it.isInCooldown(nowEpochMs) }) break
                delay(1_000L)
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .testTag("settings_modal"),
                color = MaterialTheme.colorScheme.background
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 4.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "تنظیمات کلیدهای API و مدل‌های هوش مصنوعی",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("close_settings_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "بستن تنظیمات"
                                )
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        item { Spacer(modifier = Modifier.height(4.dp)) }

                        item {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                )
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "مدیریت و سوییچ خودکار کلید و مدل",
                                                style = MaterialTheme.typography.titleSmall
                                            )
                                            Spacer(modifier = Modifier.height(2.dp))
                                            Text(
                                                text = "در صورت خطا یا Rate Limit، کلید ۴۲۹ به‌مدت ۶۰ ثانیه استراحت می‌کند و خودکار سراغ کلید و مدل بعدی می‌رود.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Switch(
                                            checked = settings.autoFailoverEnabled,
                                            onCheckedChange = onToggleAutoFailover,
                                            modifier = Modifier.testTag("auto_failover_switch")
                                        )
                                    }

                                    Spacer(modifier = Modifier.height(12.dp))
                                    HorizontalDivider()
                                    Spacer(modifier = Modifier.height(12.dp))

                                    val chunkLabel = if (settings.chunkDurationSec == 60) {
                                        "۶۰ ثانیه (۱ دقیقه)"
                                    } else {
                                        "${settings.chunkDurationSec} ثانیه"
                                    }
                                    Text(
                                        text = "طول هر چانک استخراج و ترجمه: $chunkLabel",
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = "مقدار پیش‌فرض ۱ دقیقه (۶۰ ثانیه) برای حفظ بافت مکالمه و کاهش تعداد درخواست API تنظیم شده است.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Slider(
                                        value = settings.chunkDurationSec.toFloat().coerceIn(15f, 120f),
                                        onValueChange = {
                                            val snapped = ((it / 5f).roundToInt() * 5).coerceIn(15, 120)
                                            onChunkDurationChange(snapped)
                                        },
                                        valueRange = 15f..120f,
                                        steps = 20
                                    )
                                }
                            }
                        }

                        item {
                            Card(
                                shape = RoundedCornerShape(16.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                                )
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Filled.Key,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text(
                                                text = "کلیدهای Google AI API (${settings.apiKeys.size})",
                                                style = MaterialTheme.typography.titleMedium
                                            )
                                        }
                                        if (settings.apiKeys.isNotEmpty()) {
                                            TextButton(
                                                onClick = onResetKeyCooldowns,
                                                modifier = Modifier.heightIn(min = 44.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Refresh,
                                                    contentDescription = "ریست وضعیت کلیدها",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Text("ریست وضعیت")
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = "می‌توانید چند کلید وارد کنید؛ آمار درخواست‌های موفق/ناموفق و وضعیت استراحت ۶۰ ثانیه‌ای هر کلید نمایش داده می‌شود.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )

                                    Spacer(modifier = Modifier.height(12.dp))

                                    OutlinedTextField(
                                        value = newKeyLabel,
                                        onValueChange = { newKeyLabel = it },
                                        label = { Text("نام کلید (اختیاری، مثلاً کلید اصلی)") },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                        OutlinedTextField(
                                            value = newKeyValue,
                                            onValueChange = { newKeyValue = it },
                                            label = { Text("Google AI API Key (AIza...)") },
                                            visualTransformation = PasswordVisualTransformation(),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("api_key_input"),
                                            singleLine = true,
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(10.dp))

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = {
                                                if (newKeyValue.isNotBlank()) {
                                                    onAddApiKey(newKeyLabel, newKeyValue)
                                                    newKeyLabel = ""
                                                    newKeyValue = ""
                                                }
                                            },
                                            enabled = newKeyValue.isNotBlank(),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("add_api_key_button"),
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Add,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("افزودن کلید")
                                        }

                                        OutlinedButton(
                                            onClick = onTestConnection,
                                            enabled = !isTestingConnection && settings.apiKeys.isNotEmpty(),
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("test_connection_button"),
                                            shape = RoundedCornerShape(12.dp)
                                        ) {
                                            if (isTestingConnection) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(16.dp),
                                                    strokeWidth = 2.dp
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Filled.NetworkCheck,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("تست اتصال")
                                        }
                                    }

                                    if (!connectionTestResult.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(10.dp))
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(
                                                text = connectionTestResult,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(10.dp)
                                            )
                                        }
                                    }

                                    if (settings.apiKeys.isNotEmpty()) {
                                        Spacer(modifier = Modifier.height(12.dp))
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            settings.apiKeys.forEachIndexed { index, entry ->
                                                ApiKeyRow(
                                                    entry = entry,
                                                    nowEpochMs = nowEpochMs,
                                                    canMoveUp = index > 0,
                                                    canMoveDown = index < settings.apiKeys.lastIndex,
                                                    onToggle = { onToggleApiKey(entry.id, it) },
                                                    onMoveUp = { onMoveApiKey(entry.id, -1) },
                                                    onMoveDown = { onMoveApiKey(entry.id, +1) },
                                                    onDelete = { onRemoveApiKey(entry.id) }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        AiTaskType.entries.forEach { task ->
                            item(key = "models_${task.name}") {
                                ModelPriorityCard(
                                    task = task,
                                    models = settings.modelsByTask[task] ?: task.defaultModels,
                                    onUpdateModels = { updated -> onUpdateModelsForTask(task, updated) }
                                )
                            }
                        }

                        item { Spacer(modifier = Modifier.height(20.dp)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApiKeyRow(
    entry: ApiKeyEntry,
    nowEpochMs: Long,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onToggle: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit
) {
    val inCooldown = entry.isInCooldown(nowEpochMs)
    val remainingSec = entry.remainingCooldownSeconds(nowEpochMs)

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.label,
                        style = MaterialTheme.typography.titleSmall
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = AiSettingsStore.maskKey(entry.key),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    val statusColor = when (entry.lastStatus) {
                        ApiKeyStatus.ACTIVE, ApiKeyStatus.READY -> MaterialTheme.colorScheme.secondary
                        ApiKeyStatus.RATE_LIMITED -> MaterialTheme.colorScheme.primary
                        ApiKeyStatus.UNAUTHORIZED, ApiKeyStatus.ERROR -> MaterialTheme.colorScheme.error
                    }
                    val statusLine = buildString {
                        if (inCooldown) {
                            append("در حال استراحت: ${remainingSec}ث")
                        } else if (entry.lastStatusMessage.isNotBlank()) {
                            append("${entry.lastStatus.labelFa}: ${entry.lastStatusMessage}")
                        } else {
                            append(entry.lastStatus.labelFa)
                        }
                        append(" • موفق: ${entry.successCount} | ناموفق: ${entry.failureCount}")
                    }
                    Text(
                        text = statusLine,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor
                    )
                }

                Switch(
                    checked = entry.enabled,
                    onCheckedChange = onToggle
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Filled.ArrowUpward, contentDescription = "افزایش اولویت")
                }
                IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Filled.ArrowDownward, contentDescription = "کاهش اولویت")
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(44.dp)) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "حذف کلید",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelPriorityCard(
    task: AiTaskType,
    models: List<String>,
    onUpdateModels: (List<String>) -> Unit
) {
    var newModelName by remember { mutableStateOf("") }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var editingText by remember { mutableStateOf("") }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = task.titleFa,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = {
                        editingIndex = null
                        onUpdateModels(task.defaultModels)
                    },
                    modifier = Modifier.heightIn(min = 44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.RestartAlt,
                        contentDescription = "بازنشانی پیش‌فرض",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("پیش‌فرض")
                }
            }
            Text(
                text = task.descriptionFa,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                models.forEachIndexed { index, modelName ->
                    val isEditingThis = editingIndex == index
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = "اولویت ${index + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))

                            if (isEditingThis) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    OutlinedTextField(
                                        value = editingText,
                                        onValueChange = { editingText = it },
                                        singleLine = true,
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val clean = editingText.trim()
                                        if (clean.isNotEmpty()) {
                                            val updated = models.toMutableList()
                                            updated[index] = clean
                                            onUpdateModels(updated)
                                        }
                                        editingIndex = null
                                    },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = "ذخیره نام مدل",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            } else {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = modelName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        editingIndex = index
                                        editingText = modelName
                                    },
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(Icons.Filled.Edit, contentDescription = "ویرایش نام مدل")
                                }
                                IconButton(
                                    onClick = {
                                        if (index > 0) {
                                            val mutable = models.toMutableList()
                                            val moved = mutable.removeAt(index)
                                            mutable.add(index - 1, moved)
                                            onUpdateModels(mutable)
                                        }
                                    },
                                    enabled = index > 0,
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(Icons.Filled.ArrowUpward, contentDescription = "بالا")
                                }
                                IconButton(
                                    onClick = {
                                        if (index < models.lastIndex) {
                                            val mutable = models.toMutableList()
                                            val moved = mutable.removeAt(index)
                                            mutable.add(index + 1, moved)
                                            onUpdateModels(mutable)
                                        }
                                    },
                                    enabled = index < models.lastIndex,
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(Icons.Filled.ArrowDownward, contentDescription = "پایین")
                                }
                                IconButton(
                                    onClick = {
                                        if (models.size > 1) {
                                            onUpdateModels(models.filterIndexed { i, _ -> i != index })
                                        }
                                    },
                                    enabled = models.size > 1,
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = "حذف مدل",
                                        tint = if (models.size > 1) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = newModelName,
                        onValueChange = { newModelName = it },
                        label = { Text("افزودن نام مدل جدید") },
                        placeholder = { Text("e.g. gemini-3.5-flash") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )
                }
                FilledTonalButton(
                    onClick = {
                        val trimmed = newModelName.trim()
                        if (trimmed.isNotEmpty()) {
                            onUpdateModels(models + trimmed)
                            newModelName = ""
                        }
                    },
                    enabled = newModelName.isNotBlank(),
                    modifier = Modifier.heightIn(min = 52.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "افزودن مدل")
                }
            }
        }
    }
}
