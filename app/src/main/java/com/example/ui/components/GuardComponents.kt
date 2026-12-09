package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import com.example.data.GuardDecisionEngine
import com.example.data.LockPresetDuration
import com.example.data.PendingChangeEntity
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

private object AppIconMemoryCache {
    private val cache = object : LruCache<String, ImageBitmap>(160) {}
    private val missingPackages = ConcurrentHashMap.newKeySet<String>()

    fun get(packageName: String): ImageBitmap? = cache.get(packageName)

    fun isKnownMissing(packageName: String): Boolean = missingPackages.contains(packageName)

    fun put(packageName: String, bitmap: ImageBitmap) {
        missingPackages.remove(packageName)
        cache.put(packageName, bitmap)
    }

    fun markMissing(packageName: String) {
        missingPackages.add(packageName)
    }
}

@Composable
fun StatusPill(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    isWarning: Boolean = false
) {
    val bgColor = when {
        isWarning -> MaterialTheme.colorScheme.errorContainer
        active -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val textColor = when {
        isWarning -> MaterialTheme.colorScheme.onErrorContainer
        active -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(100.dp),
        color = bgColor
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun AppPackageIcon(
    packageName: String,
    appName: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    highlighted: Boolean = false
) {
    val context = LocalContext.current
    val cachedBitmap = remember(packageName) { AppIconMemoryCache.get(packageName) }
    val bitmap by produceState<ImageBitmap?>(initialValue = cachedBitmap, packageName) {
        if (cachedBitmap != null || AppIconMemoryCache.isKnownMissing(packageName)) {
            value = cachedBitmap
            return@produceState
        }
        value = withContext(Dispatchers.IO) {
            val loaded = runCatching {
                val drawable = context.packageManager.getApplicationIcon(packageName)
                drawable.toBitmap(width = 96, height = 96).asImageBitmap()
            }.getOrNull()
            if (loaded != null) {
                AppIconMemoryCache.put(packageName, loaded)
            } else {
                AppIconMemoryCache.markMissing(packageName)
            }
            loaded
        }
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap!!,
            contentDescription = "$appName icon",
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp))
        )
    } else {
        Surface(
            modifier = modifier.size(size),
            shape = RoundedCornerShape(12.dp),
            color = if (highlighted) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHighest
            }
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = appName.take(1).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (highlighted) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

@Composable
fun PendingChangesCard(
    pendingChanges: List<PendingChangeEntity>,
    nowMs: Long,
    onConfirmReady: (PendingChangeEntity) -> Unit,
    onCancel: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (pendingChanges.isEmpty()) return

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.HourglassTop,
                    contentDescription = "Pending cooldowns",
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Cooldown Queue",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }

            pendingChanges.forEach { item ->
                val isReady = nowMs >= item.readyAtMs
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.targetLabel,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isReady) {
                                    "Ready to unlock"
                                } else {
                                    GuardDecisionEngine.formatRemainingTime(item.readyAtMs, nowMs)
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                color = if (isReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                            )
                        }
                        if (isReady) {
                            Button(
                                onClick = { onConfirmReady(item) },
                                modifier = Modifier
                                    .height(40.dp)
                                    .testTag("apply_pending_${item.id}"),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Unlock")
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        IconButton(
                            onClick = { onCancel(item.id) },
                            modifier = Modifier.testTag("cancel_pending_${item.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Cancel cooldown for ${item.targetLabel}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PermissionRowItem(
    title: String,
    subtitle: String? = null,
    icon: ImageVector,
    granted: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .testTag(tag),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            width = 1.dp,
            color = if (granted) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            if (granted) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = "$title active",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(label = "ENABLE", active = false, isWarning = true)
                    Icon(
                        imageVector = Icons.Outlined.ChevronRight,
                        contentDescription = "Open settings",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun ShieldToggleCard(
    title: String,
    icon: ImageVector,
    checked: Boolean,
    lockedByStrictMode: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit,
    description: String? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable { onCheckedChange(!checked) }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (lockedByStrictMode && checked) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "Locked by strict mode",
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                if (!description.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(10.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag(tag)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DurationPickerDialog(
    title: String,
    showStrictOptions: Boolean,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (durationMs: Long, strict: Boolean, persistReinstall: Boolean, unlockCooldownMinutes: Int) -> Unit,
    subtitle: String? = null
) {
    var selectedPresetIndex by remember { mutableIntStateOf(1) }
    var useCustom by remember { mutableStateOf(false) }
    var customDays by remember { mutableStateOf("0") }
    var customHours by remember { mutableStateOf("2") }
    var customMinutes by remember { mutableStateOf("0") }
    var strictLock by remember { mutableStateOf(true) }
    var persistReinstall by remember { mutableStateOf(true) }
    var unlockCooldownMinutes by remember { mutableIntStateOf(0) }

    val computedDurationMs = remember(
        selectedPresetIndex,
        useCustom,
        customDays,
        customHours,
        customMinutes
    ) {
        if (!useCustom) {
            LockPresetDuration.PRESETS[selectedPresetIndex].durationMs
        } else {
            val d = customDays.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val h = customHours.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val m = customMinutes.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            (d * LockPresetDuration.DAY_MS) +
                (h * LockPresetDuration.HOUR_MS) +
                (m * LockPresetDuration.MINUTE_MS)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = title, style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    LockPresetDuration.PRESETS.forEachIndexed { index, preset ->
                        FilterChip(
                            selected = !useCustom && selectedPresetIndex == index,
                            onClick = {
                                useCustom = false
                                selectedPresetIndex = index
                            },
                            label = { Text(preset.label, style = MaterialTheme.typography.labelLarge) },
                            modifier = Modifier.testTag("preset_duration_${preset.shortLabel}")
                        )
                    }
                    FilterChip(
                        selected = useCustom,
                        onClick = { useCustom = true },
                        label = { Text("Custom") },
                        modifier = Modifier.testTag("preset_duration_custom")
                    )
                }

                if (useCustom) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customDays,
                            onValueChange = { customDays = it.filter(Char::isDigit).take(3) },
                            label = { Text("Days") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("custom_days_input")
                        )
                        OutlinedTextField(
                            value = customHours,
                            onValueChange = { customHours = it.filter(Char::isDigit).take(2) },
                            label = { Text("Hours") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("custom_hours_input")
                        )
                        OutlinedTextField(
                            value = customMinutes,
                            onValueChange = { customMinutes = it.filter(Char::isDigit).take(3) },
                            label = { Text("Mins") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("custom_minutes_input")
                        )
                    }
                }

                if (showStrictOptions) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Strict Lock", style = MaterialTheme.typography.titleMedium)
                        Switch(
                            checked = strictLock,
                            onCheckedChange = { strictLock = it },
                            modifier = Modifier.testTag("dialog_strict_lock_switch")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Reinstall Memory", style = MaterialTheme.typography.titleMedium)
                        Switch(
                            checked = persistReinstall,
                            onCheckedChange = { persistReinstall = it },
                            modifier = Modifier.testTag("dialog_reinstall_persist_switch")
                        )
                    }

                    Text("Unlock Cooldown (Optional)", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(0 to "Off", 5 to "5m", 15 to "15m", 30 to "30m", 60 to "1h", 1440 to "24h").forEach { (mins, lbl) ->
                            FilterChip(
                                selected = unlockCooldownMinutes == mins,
                                onClick = { unlockCooldownMinutes = mins },
                                label = { Text(lbl) },
                                modifier = Modifier.testTag("app_cooldown_$mins")
                            )
                        }
                    }
                }

                if (computedDurationMs <= 0L) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = "Invalid duration",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Enter at least 1 minute.",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                } else {
                    Text(
                        text = "Duration: ${formatMillisReadable(computedDurationMs)}",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (computedDurationMs > 0L) {
                        onConfirm(computedDurationMs, strictLock, persistReinstall, unlockCooldownMinutes)
                    }
                },
                enabled = computedDurationMs > 0L,
                modifier = Modifier.testTag("dialog_confirm_lock_button")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("dialog_cancel_lock_button")
            ) {
                Text("Cancel")
            }
        }
    )
}

private fun formatMillisReadable(ms: Long): String {
    val totalMinutes = ms / 60_000L
    val days = totalMinutes / 1440L
    val hours = (totalMinutes % 1440L) / 60L
    val mins = totalMinutes % 60L
    return buildString {
        if (days > 0) append("${days}d ")
        if (hours > 0) append("${hours}h ")
        if (mins > 0 || (days == 0L && hours == 0L)) append("${mins}m")
    }.trim()
}

@Composable
fun FrictionChallengeDialog(
    actionLabel: String,
    onDismiss: () -> Unit,
    onVerified: () -> Unit
) {
    val challengeCode = remember { GuardDecisionEngine.generateChallengeCode(16) }
    var typedCode by remember { mutableStateOf("") }
    val normalizedMatch = typedCode.trim().equals(challengeCode, ignoreCase = true)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = "Verify to $actionLabel", style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = challengeCode,
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(14.dp)
                    )
                }
                OutlinedTextField(
                    value = typedCode,
                    onValueChange = { typedCode = it.uppercase() },
                    label = { Text("Type code") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("friction_challenge_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onVerified,
                enabled = normalizedMatch,
                modifier = Modifier.testTag("friction_challenge_confirm")
            ) {
                Text("Confirm")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("friction_challenge_cancel")
            ) {
                Text("Cancel")
            }
        }
    )
}
