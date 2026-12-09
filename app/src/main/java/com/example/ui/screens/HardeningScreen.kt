package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AppBlocking
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SettingsApplications
import androidx.compose.material.icons.filled.SyncLock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.GuardDecisionEngine
import com.example.data.GuardEventEntity
import com.example.data.GuardSettingsState
import com.example.data.PendingChangeEntity
import com.example.ui.GuardUiState
import com.example.ui.components.DurationPickerDialog
import com.example.ui.components.PendingChangesCard
import com.example.ui.components.ShieldToggleCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HardeningScreen(
    uiState: GuardUiState,
    onUpdateSetting: (settingKey: String, label: String, transform: (GuardSettingsState) -> GuardSettingsState) -> Unit,
    onEngageMasterCommitment: (Long) -> Unit,
    onRequestDeviceAdmin: () -> Unit,
    onConfirmPendingChange: (PendingChangeEntity) -> Unit,
    onCancelPendingChange: (String) -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCommitmentDialog by remember { mutableStateOf(false) }
    var showCustomCooldownDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (uiState.pendingChanges.isNotEmpty()) {
            item {
                PendingChangesCard(
                    pendingChanges = uiState.pendingChanges,
                    nowMs = uiState.nowMs,
                    onConfirmReady = onConfirmPendingChange,
                    onCancel = onCancelPendingChange
                )
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (uiState.isMasterLocked) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = "Strict commitment",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = "Strict Commitment", style = MaterialTheme.typography.titleLarge)
                        }
                        StatusPill(
                            label = if (uiState.isMasterLocked) {
                                GuardDecisionEngine.formatRemainingTime(uiState.settings.masterLockUntilMs, uiState.nowMs)
                            } else {
                                "OFF"
                            },
                            active = uiState.isMasterLocked
                        )
                    }

                    Button(
                        onClick = { showCommitmentDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("set_master_commitment_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(if (uiState.isMasterLocked) "Extend Commitment" else "Lock All Shields")
                    }
                }
            }
        }

        // Setting-Change Cooldown Card (Optional & Non-Bypassable)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.HourglassBottom,
                                contentDescription = "Setting change cooldown",
                                tint = if (uiState.settings.settingChangeCooldownEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "Setting-Change Cooldown",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = if (uiState.settings.settingChangeCooldownEnabled) {
                                        "${uiState.settings.settingChangeCooldownMinutes}m delay + notification"
                                    } else {
                                        "Optional"
                                    },
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                    color = if (uiState.settings.settingChangeCooldownEnabled) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                        Switch(
                            checked = uiState.settings.settingChangeCooldownEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateSetting(
                                    "settingChangeCooldownEnabled",
                                    "Disable Setting Cooldown"
                                ) { it.copy(settingChangeCooldownEnabled = enabled) }
                            },
                            modifier = Modifier.testTag("toggle_setting_cooldown")
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(1 to "1m", 5 to "5m", 15 to "15m", 30 to "30m", 60 to "1h", 1440 to "24h").forEach { (mins, lbl) ->
                            FilterChip(
                                selected = uiState.settings.settingChangeCooldownMinutes == mins,
                                onClick = {
                                    onUpdateSetting(
                                        "settingChangeCooldownMinutes:$mins",
                                        "Set Cooldown to $lbl"
                                    ) {
                                        it.copy(
                                            settingChangeCooldownEnabled = true,
                                            settingChangeCooldownMinutes = mins
                                        )
                                    }
                                },
                                label = { Text(lbl) },
                                modifier = Modifier.testTag("setting_cooldown_$mins")
                            )
                        }
                        FilterChip(
                            selected = uiState.settings.settingChangeCooldownMinutes !in listOf(1, 5, 15, 30, 60, 1440),
                            onClick = { showCustomCooldownDialog = true },
                            label = { Text("Custom") },
                            modifier = Modifier.testTag("setting_cooldown_custom")
                        )
                    }
                }
            }
        }

        item {
            Text(
                text = "Protections",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        item {
            ShieldToggleCard(
                title = "Hide App in Settings",
                icon = Icons.Filled.SettingsApplications,
                checked = uiState.settings.antiSettingsView,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_anti_settings",
                onCheckedChange = { enabled ->
                    onUpdateSetting("antiSettingsView", "Disable Hide in Settings") {
                        it.copy(antiSettingsView = enabled)
                    }
                }
            )
        }

        item {
            ShieldToggleCard(
                title = "Anti-Restart / Power Menu",
                icon = Icons.Filled.PowerSettingsNew,
                checked = uiState.settings.antiPowerRestart,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_anti_power",
                onCheckedChange = { enabled ->
                    onUpdateSetting("antiPowerRestart", "Disable Anti-Restart Shield") {
                        it.copy(antiPowerRestart = enabled)
                    }
                }
            )
        }

        item {
            ShieldToggleCard(
                title = "Auto-Block New Apps",
                icon = Icons.Filled.AppBlocking,
                checked = uiState.settings.autoBlockNewApps,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_auto_block_new",
                onCheckedChange = { enabled ->
                    onUpdateSetting("autoBlockNewApps", "Disable Auto-Block New Apps") {
                        it.copy(autoBlockNewApps = enabled)
                    }
                }
            )
        }

        item {
            ShieldToggleCard(
                title = "Reinstall Memory Lock",
                icon = Icons.Filled.SyncLock,
                checked = uiState.settings.reinstallMemoryLock,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_reinstall_memory",
                onCheckedChange = { enabled ->
                    onUpdateSetting("reinstallMemoryLock", "Disable Reinstall Memory") {
                        it.copy(reinstallMemoryLock = enabled)
                    }
                }
            )
        }

        item {
            ShieldToggleCard(
                title = "16-Char Typing Challenge",
                icon = Icons.Filled.Password,
                checked = uiState.settings.challengeLockEnabled,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_challenge_lock",
                onCheckedChange = { enabled ->
                    onUpdateSetting("challengeLockEnabled", "Disable Typing Challenge") {
                        it.copy(challengeLockEnabled = enabled)
                    }
                }
            )
        }

        item {
            val scheduleActiveNow = GuardDecisionEngine.isWithinFocusSchedule(
                uiState.settings,
                GuardDecisionEngine.currentMinuteOfDay(uiState.nowMs)
            )
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Schedule,
                                contentDescription = "Focus schedule",
                                tint = if (uiState.settings.scheduleEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(text = "Daily Focus Schedule", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = "${GuardDecisionEngine.formatMinuteOfDay(uiState.settings.scheduleStartMinutes)} – ${GuardDecisionEngine.formatMinuteOfDay(uiState.settings.scheduleEndMinutes)}" +
                                        if (scheduleActiveNow) " • ACTIVE" else "",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                    color = if (scheduleActiveNow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Switch(
                            checked = uiState.settings.scheduleEnabled,
                            onCheckedChange = { enabled ->
                                onUpdateSetting("scheduleEnabled", "Disable Focus Schedule") {
                                    it.copy(scheduleEnabled = enabled)
                                }
                            },
                            modifier = Modifier.testTag("toggle_focus_schedule")
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = uiState.settings.scheduleStartMinutes == 9 * 60 && uiState.settings.scheduleEndMinutes == 17 * 60,
                            onClick = {
                                onUpdateSetting("schedulePreset", "Update Focus Schedule") {
                                    it.copy(scheduleEnabled = true, scheduleStartMinutes = 9 * 60, scheduleEndMinutes = 17 * 60)
                                }
                            },
                            label = { Text("09:00–17:00") },
                            modifier = Modifier.testTag("schedule_preset_work")
                        )
                        FilterChip(
                            selected = uiState.settings.scheduleStartMinutes == 22 * 60 && uiState.settings.scheduleEndMinutes == 7 * 60,
                            onClick = {
                                onUpdateSetting("schedulePreset", "Update Focus Schedule") {
                                    it.copy(scheduleEnabled = true, scheduleStartMinutes = 22 * 60, scheduleEndMinutes = 7 * 60)
                                }
                            },
                            label = { Text("22:00–07:00") },
                            modifier = Modifier.testTag("schedule_preset_sleep")
                        )
                        FilterChip(
                            selected = uiState.settings.scheduleStartMinutes == 7 * 60 && uiState.settings.scheduleEndMinutes == 23 * 60,
                            onClick = {
                                onUpdateSetting("schedulePreset", "Update Focus Schedule") {
                                    it.copy(scheduleEnabled = true, scheduleStartMinutes = 7 * 60, scheduleEndMinutes = 23 * 60)
                                }
                            },
                            label = { Text("07:00–23:00") },
                            modifier = Modifier.testTag("schedule_preset_allday")
                        )
                    }
                }
            }
        }

        if (!uiState.permissions.deviceAdminEnabled) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AdminPanelSettings,
                            contentDescription = "Uninstall prevention",
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = "Device Admin Protection",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = onRequestDeviceAdmin,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("hardening_enable_admin_button")
                        ) {
                            Text("Enable")
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.History,
                        contentDescription = "Activity log",
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = "Activity Log", style = MaterialTheme.typography.titleLarge)
                }
                if (uiState.events.isNotEmpty()) {
                    TextButton(
                        onClick = onClearLogs,
                        modifier = Modifier.testTag("clear_logs_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteSweep,
                            contentDescription = "Clear logs",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Clear")
                    }
                }
            }
        }

        if (uiState.events.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Text(
                        text = "No events yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(uiState.events, key = { it.id }) { event ->
                EventLogCard(event = event)
            }
        }
    }

    if (showCommitmentDialog) {
        DurationPickerDialog(
            title = "Strict Commitment",
            showStrictOptions = false,
            confirmLabel = "Engage",
            onDismiss = { showCommitmentDialog = false },
            onConfirm = { durationMs, _, _, _ ->
                showCommitmentDialog = false
                onEngageMasterCommitment(durationMs)
            }
        )
    }

    if (showCustomCooldownDialog) {
        var minsInput by remember { mutableStateOf(uiState.settings.settingChangeCooldownMinutes.toString()) }
        val parsed = minsInput.toIntOrNull()?.coerceIn(1, 1440) ?: 0
        AlertDialog(
            onDismissRequest = { showCustomCooldownDialog = false },
            title = { Text("Custom Cooldown (Minutes)") },
            text = {
                OutlinedTextField(
                    value = minsInput,
                    onValueChange = { minsInput = it.filter(Char::isDigit).take(4) },
                    label = { Text("Minutes (1–1440)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("custom_cooldown_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (parsed > 0) {
                            showCustomCooldownDialog = false
                            onUpdateSetting(
                                "settingChangeCooldownMinutes:$parsed",
                                "Set Cooldown to ${parsed}m"
                            ) {
                                it.copy(
                                    settingChangeCooldownEnabled = true,
                                    settingChangeCooldownMinutes = parsed
                                )
                            }
                        }
                    },
                    enabled = parsed > 0,
                    modifier = Modifier.testTag("custom_cooldown_confirm")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomCooldownDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun EventLogCard(event: GuardEventEntity) {
    val formatter = remember { SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (event.countsAsWarning) {
                    StatusPill(label = "+1 WARN", active = false, isWarning = true)
                }
            }
            Text(
                text = event.detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = formatter.format(Date(event.timestampMs)),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
