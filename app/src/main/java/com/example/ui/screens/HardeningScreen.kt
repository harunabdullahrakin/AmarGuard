package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AppBlocking
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.SettingsApplications
import androidx.compose.material.icons.filled.SyncLock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.unit.dp
import com.example.data.GuardDecisionEngine
import com.example.data.GuardEventEntity
import com.example.data.GuardSettingsState
import com.example.ui.GuardUiState
import com.example.ui.components.DurationPickerDialog
import com.example.ui.components.ShieldToggleCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HardeningScreen(
    uiState: GuardUiState,
    onUpdateSettings: ((GuardSettingsState) -> GuardSettingsState) -> Unit,
    onEngageMasterCommitment: (Long) -> Unit,
    onRequestDeviceAdmin: () -> Unit,
    onClearLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCommitmentDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Master Commitment Lock Card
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
                    modifier = Modifier.padding(18.dp),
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
                            Text(
                                text = "Strict Commitment Mode",
                                style = MaterialTheme.typography.titleLarge
                            )
                        }
                        StatusPill(
                            label = if (uiState.isMasterLocked) "LOCKED" else "FLEXIBLE",
                            active = uiState.isMasterLocked
                        )
                    }

                    Text(
                        text = if (uiState.isMasterLocked) {
                            "Anti-tamper shields, Shorts blockers, and active locks cannot be disabled for ${GuardDecisionEngine.formatRemainingTime(uiState.settings.masterLockUntilMs, uiState.nowMs)}."
                        } else {
                            "Lock your SelfGuard configuration for 1, 2, 7, 8, 30 days or custom time so you cannot turn off protection during a moment of weakness."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = { showCommitmentDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("set_master_commitment_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(if (uiState.isMasterLocked) "Extend Commitment Timer" else "Lock All Shields Now")
                    }
                }
            }
        }

        // 2. Anti-Tamper & Device Hardening Toggles
        item {
            Text(
                text = "Anti-Tamper & Bypass Prevention",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        item {
            ShieldToggleCard(
                title = "Block Viewing App in Settings",
                description = "Intercepts System Settings, App Info, Accessibility & Device Admin screens mentioning SelfGuard during active locks",
                icon = Icons.Filled.SettingsApplications,
                checked = uiState.settings.antiSettingsView,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_anti_settings",
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(antiSettingsView = enabled) }
                }
            )
        }

        item {
            ShieldToggleCard(
                title = "Anti-Restart / Power Menu Shield",
                description = "Dismisses software Power Off & Restart menus while an active lock is running (hardware long-press resets are OS-level)",
                icon = Icons.Filled.PowerSettingsNew,
                checked = uiState.settings.antiPowerRestart,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_anti_power",
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(antiPowerRestart = enabled) }
                }
            )
        }

        item {
            ShieldToggleCard(
                title = "Auto-Block Newly Installed Apps",
                description = "Automatically locks any new app installed while a commitment lock is active",
                icon = Icons.Filled.AppBlocking,
                checked = uiState.settings.autoBlockNewApps,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_auto_block_new",
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(autoBlockNewApps = enabled) }
                }
            )
        }

        item {
            ShieldToggleCard(
                title = "Reinstall Memory Lock",
                description = "Persists app locks even if a blocked app is uninstalled and reinstalled later",
                icon = Icons.Filled.SyncLock,
                checked = uiState.settings.reinstallMemoryLock,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_reinstall_memory",
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(reinstallMemoryLock = enabled) }
                }
            )
        }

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
                        tint = if (uiState.permissions.deviceAdminEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.tertiary
                        }
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Uninstall & Reboot Guard",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (uiState.permissions.deviceAdminEnabled) {
                                "Device Admin active: blocks direct uninstall and restarts shield on reboot."
                            } else {
                                "Activate Device Admin to prevent direct uninstall and enable boot protection."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!uiState.permissions.deviceAdminEnabled) {
                        Spacer(modifier = Modifier.width(8.dp))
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

        // 3. Infraction & Shield Activity Log
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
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
                    Text(
                        text = "Shield Activity & Warnings",
                        style = MaterialTheme.typography.titleLarge
                    )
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
                        text = "No blocked attempts or warnings recorded yet. When SelfGuard intercepts an app, Shorts feed, blocked site, or Settings tamper, it appears here.",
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
            title = "Strict Commitment Lock",
            subtitle = "Locks all active shields and anti-tamper protections for 1, 2, 7, 8, 30 days or custom duration.",
            showStrictOptions = false,
            confirmLabel = "Engage Commitment",
            onDismiss = { showCommitmentDialog = false },
            onConfirm = { durationMs, _, _ ->
                showCommitmentDialog = false
                onEngageMasterCommitment(durationMs)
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
                style = MaterialTheme.typography.bodyMedium,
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
