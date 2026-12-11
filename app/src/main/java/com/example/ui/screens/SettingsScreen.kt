package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.ColorLens
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.SystemUpdate
import com.example.BuildConfig
import com.example.data.AppLockType
import com.example.data.AppThemeColor
import com.example.data.AppUpdateUiState
import com.example.data.CooldownActionResult
import com.example.data.GuardSettingsState
import com.example.service.GuardWidgetUpdater
import com.example.ui.CloudAccountInfo
import com.example.ui.CloudSyncStatus
import com.example.ui.GuardUiState
import com.example.ui.components.AppLockDisableDialog
import com.example.ui.components.AppLockSetupDialog
import com.example.ui.components.ParentEmergencyUnlockCard
import com.example.ui.components.PermissionRowItem
import com.example.ui.components.StatusPill
import com.example.ui.components.TimeBasedScheduleCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: GuardUiState,
    cloudAccount: CloudAccountInfo?,
    cloudSyncStatus: CloudSyncStatus?,
    linkedDeviceCount: Int,
    onlineDeviceCount: Int,
    onOpenDevicesSync: () -> Unit,
    onToggleDarkMode: () -> Unit,
    onSelectThemeColor: (AppThemeColor) -> Unit,
    onConfigureAppLock: (
        type: AppLockType,
        newSecret: String,
        currentSecret: String?,
        lockOnBackground: Boolean,
        onFinished: (Result<Unit>) -> Unit
    ) -> Unit,
    onDisableAppLock: (currentSecret: String, onFinished: (CooldownActionResult) -> Unit) -> Unit,
    onToggleAppLockOnBackground: (Boolean) -> Unit,
    onLockAppNow: () -> Unit,
    onSaveParentEmergencyEmail: (email: String, lockImmediately: Boolean) -> Unit,
    onLockParentEmergencyEmail: () -> Unit,
    onSendParentEmergencyCode: () -> Unit,
    onVerifyParentEmergencyCode: (code: String, onCleared: () -> Unit) -> Unit,
    onRequestAccessibility: () -> Unit,
    onRequestDeviceAdmin: () -> Unit,
    onRequestOverlay: () -> Unit,
    onRequestBatteryUnrestricted: () -> Unit,
    onToggleVpn: (Boolean) -> Unit,
    onRequestNotifications: () -> Unit,
    onUpdateWarningThreshold: (Int) -> Unit,
    onUpdateLockdownMinutes: (Int) -> Unit,
    onInstantCooldown: () -> Unit,
    onOpenAdvancedSettings: () -> Unit,
    onReopenPermissionsSetup: () -> Unit,
    onWidgetPinFeedback: (String) -> Unit,
    onUpdateSchedule: (settingKey: String, label: String, transform: (GuardSettingsState) -> GuardSettingsState) -> Unit = { _, _, _ -> },
    appUpdateState: AppUpdateUiState = AppUpdateUiState(),
    onCheckForUpdate: () -> Unit = {},
    onOpenUpdateDownload: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showAppLockSetupDialog by remember { mutableStateOf(false) }
    var showAppLockDisableDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // -1. Google Account & Multi-Device Sync Hub
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenDevicesSync() }
                    .testTag("settings_cloud_sync_card"),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.38f)
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CloudDone,
                                contentDescription = "Google Cloud Sync",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text(
                                    text = cloudAccount?.displayName?.ifBlank { "Google Account" }
                                        ?: "Offline Local Mode",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = cloudAccount?.email
                                        ?: if (cloudAccount != null) "Signed in with Google" else "Sign in with Google to sync across devices",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        StatusPill(
                            label = when {
                                cloudAccount == null -> "LOCAL ONLY"
                                cloudSyncStatus?.isSyncing == true && linkedDeviceCount == 0 -> "SYNCING"
                                linkedDeviceCount > 0 -> "$onlineDeviceCount/$linkedDeviceCount ONLINE"
                                else -> "CONNECTED"
                            },
                            active = cloudAccount != null && cloudSyncStatus?.errorMessage == null
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenDevicesSync,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_open_devices_sync_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Devices,
                            contentDescription = "Manage synced devices",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (cloudAccount != null) "Multi-Device, Chrome & Desktop Sync"
                            else "Sign in with Google to Enable Sync"
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Open"
                        )
                    }
                }
            }
        }

        // 0. App Launch Lock (4-Digit PIN or Password)
        item {
            val hasLock = uiState.settings.hasAppLock
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_app_lock_card"),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (hasLock) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                )
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = "AmarGuard App Lock",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text(
                                    text = "App Lock (PIN / Password)",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (hasLock) {
                                        "Protected on load with ${uiState.settings.appLockType.label}"
                                    } else {
                                        "Require a 4-digit PIN or password to open AmarGuard"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        StatusPill(
                            label = uiState.settings.appLockType.label.uppercase(),
                            active = hasLock
                        )
                    }

                    if (hasLock) {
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
                                    imageVector = Icons.Filled.Key,
                                    contentDescription = "Lock on leave",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "Lock when leaving app",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            Switch(
                                checked = uiState.settings.appLockOnBackground,
                                onCheckedChange = onToggleAppLockOnBackground,
                                modifier = Modifier.testTag("settings_applock_bg_switch")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { showAppLockSetupDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .testTag("settings_change_applock_button")
                            ) {
                                Text("Change")
                            }
                            OutlinedButton(
                                onClick = onLockAppNow,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .testTag("settings_lock_now_button")
                            ) {
                                Text("Lock Now")
                            }
                            OutlinedButton(
                                onClick = { showAppLockDisableDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp)
                                    .testTag("settings_disable_applock_button")
                            ) {
                                Text("Turn Off")
                            }
                        }
                    } else {
                        Button(
                            onClick = { showAppLockSetupDialog = true },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("settings_setup_applock_button")
                        ) {
                            Text("Set 4-Digit PIN or Password")
                        }
                    }
                }
            }
        }

        // 0b. Parent Emergency Email Unlock
        item {
            ParentEmergencyUnlockCard(
                settings = uiState.settings,
                nowMs = uiState.nowMs,
                isSendingEmail = uiState.isSendingEmergencyEmail,
                onSaveParentEmail = onSaveParentEmergencyEmail,
                onLockParentEmail = onLockParentEmergencyEmail,
                onSendEmergencyCode = onSendParentEmergencyCode,
                onVerifyEmergencyCode = onVerifyParentEmergencyCode
            )
        }

        // 1. Theme Mode & Accent Theme Colors
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.ColorLens,
                            contentDescription = "Theme colors",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = "Theme & Colors", style = MaterialTheme.typography.titleLarge)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.DarkMode,
                                contentDescription = "Dark theme",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(text = "Dark Mode", style = MaterialTheme.typography.titleMedium)
                        }
                        Switch(
                            checked = uiState.settings.darkModePreferred,
                            onCheckedChange = { onToggleDarkMode() },
                            modifier = Modifier.testTag("settings_dark_mode_switch")
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        AppThemeColor.entries.forEach { colorOption ->
                            val selected = uiState.settings.themeColor == colorOption
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clickable { onSelectThemeColor(colorOption) }
                                    .testTag("theme_color_${colorOption.name.lowercase()}")
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    border = if (selected) {
                                        BorderStroke(3.dp, MaterialTheme.colorScheme.onSurface)
                                    } else {
                                        BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                    },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color(colorOption.accentHex)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Filled.Check,
                                                contentDescription = "${colorOption.label} selected",
                                                tint = Color.Black,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = colorOption.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Home Screen Widgets
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Widgets,
                            contentDescription = "Home screen widgets",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = "Home Screen Widgets", style = MaterialTheme.typography.titleLarge)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                val ok = GuardWidgetUpdater.requestPinShieldWidget(context)
                                onWidgetPinFeedback(
                                    if (ok) "Confirm Shield & Streak widget on home screen."
                                    else "Long-press your home screen -> Widgets -> AmarGuard."
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("pin_shield_widget_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Shield Widget")
                        }
                        OutlinedButton(
                            onClick = {
                                val ok = GuardWidgetUpdater.requestPinCalmWidget(context)
                                onWidgetPinFeedback(
                                    if (ok) "Confirm Calm Mode widget on home screen."
                                    else "Long-press your home screen -> Widgets -> Calm Mode."
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("pin_calm_widget_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Calm Widget")
                        }
                    }
                }
            }
        }

        // 3. System Permissions (Moved from Home Screen)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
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
                                imageVector = Icons.Filled.Security,
                                contentDescription = "System permissions",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = "Permissions", style = MaterialTheme.typography.titleLarge)
                        }
                        StatusPill(
                            label = "${uiState.permissions.grantedCount}/6",
                            active = uiState.permissions.allRequiredGranted
                        )
                    }

                    PermissionRowItem(
                        title = "Accessibility Shield",
                        icon = Icons.Outlined.AccessibilityNew,
                        granted = uiState.permissions.accessibilityEnabled,
                        tag = "perm_accessibility_row",
                        onClick = onRequestAccessibility
                    )

                    PermissionRowItem(
                        title = "App Overlay Priority 1",
                        icon = Icons.Filled.Layers,
                        granted = uiState.permissions.overlayEnabled,
                        tag = "perm_overlay_row",
                        onClick = onRequestOverlay
                    )

                    PermissionRowItem(
                        title = "Device Admin",
                        icon = Icons.Filled.AdminPanelSettings,
                        granted = uiState.permissions.deviceAdminEnabled,
                        tag = "perm_admin_row",
                        onClick = onRequestDeviceAdmin
                    )

                    PermissionRowItem(
                        title = "Unrestricted Battery",
                        icon = Icons.Filled.BatteryChargingFull,
                        granted = uiState.permissions.batteryUnrestricted,
                        tag = "perm_battery_row",
                        onClick = onRequestBatteryUnrestricted
                    )

                    PermissionRowItem(
                        title = "DNS & IP VPN Shield",
                        icon = Icons.Filled.VpnLock,
                        granted = uiState.settings.vpnFilterEnabled && uiState.permissions.vpnPrepared,
                        tag = "perm_vpn_row",
                        onClick = { onToggleVpn(!uiState.settings.vpnFilterEnabled) }
                    )

                    PermissionRowItem(
                        title = "Guard Notifications",
                        icon = Icons.Filled.NotificationsActive,
                        granted = uiState.permissions.notificationsGranted,
                        tag = "perm_notifications_row",
                        onClick = onRequestNotifications
                    )

                    if (!uiState.permissions.allRequiredGranted) {
                        OutlinedButton(
                            onClick = onReopenPermissionsSetup,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("reopen_permissions_setup_button")
                        ) {
                            Text("Open Guided Setup Wizard")
                        }
                    }
                }
            }
        }

        // 4. Warning Auto-Lock (Moved from Home Screen)
        item {
            val warningProgress = (uiState.settings.warningCount.toFloat() /
                uiState.settings.warningThreshold.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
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
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = "Warning system",
                                tint = MaterialTheme.colorScheme.tertiary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = "Warning Auto-Lock", style = MaterialTheme.typography.titleLarge)
                        }
                        StatusPill(
                            label = "${uiState.settings.warningCount}/${uiState.settings.warningThreshold}",
                            active = uiState.settings.warningCount == 0,
                            isWarning = uiState.settings.warningCount > 0
                        )
                    }

                    LinearProgressIndicator(
                        progress = { warningProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(100.dp)),
                        color = if (uiState.settings.warningCount >= uiState.settings.warningThreshold - 1) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.tertiary
                        },
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )

                    Text(text = "Warning Limit", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(2, 3, 5, 7, 10).forEach { limit ->
                            FilterChip(
                                selected = uiState.settings.warningThreshold == limit,
                                onClick = { onUpdateWarningThreshold(limit) },
                                label = { Text("$limit") },
                                modifier = Modifier.testTag("warn_limit_$limit")
                            )
                        }
                    }

                    Text(text = "Lockdown Duration", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(1, 3, 5, 10, 15).forEach { mins ->
                            FilterChip(
                                selected = uiState.settings.lockdownDurationMinutes == mins,
                                onClick = { onUpdateLockdownMinutes(mins) },
                                label = { Text("${mins}m") },
                                modifier = Modifier.testTag("lockdown_mins_$mins")
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onInstantCooldown,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("instant_cooldown_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Timer,
                            contentDescription = "Instant phone lock",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Lock Phone (${uiState.settings.lockdownDurationMinutes}m)")
                    }
                }
            }
        }

        // 4b. Exact Time-Based Block (Timezone-Aware)
        item {
            TimeBasedScheduleCard(
                settings = uiState.settings,
                nowMs = uiState.nowMs,
                onUpdateSchedule = onUpdateSchedule
            )
        }

        // 5. App Updates (GitHub Releases)
        item {
            val info = appUpdateState.info
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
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
                                imageVector = Icons.Filled.SystemUpdate,
                                contentDescription = "App updates",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = "App Updates", style = MaterialTheme.typography.titleLarge)
                        }
                        StatusPill(
                            label = when {
                                appUpdateState.isChecking -> "CHECKING"
                                appUpdateState.hasUpdate -> "v${info?.latestVersion} NEW"
                                else -> "v${BuildConfig.VERSION_NAME}"
                            },
                            active = !appUpdateState.hasUpdate,
                            isWarning = appUpdateState.hasUpdate
                        )
                    }

                    Text(
                        text = when {
                            appUpdateState.hasUpdate && info != null ->
                                "New GitHub Release v${info.latestVersion} is available (installed: v${info.currentVersion})."
                            else ->
                                "Installed v${BuildConfig.VERSION_NAME}. Checks GitHub Releases automatically for easy upgrades."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    appUpdateState.errorMessage?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onCheckForUpdate,
                            enabled = !appUpdateState.isChecking,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("check_app_update_button")
                        ) {
                            Text(if (appUpdateState.isChecking) "Checking..." else "Check Updates")
                        }

                        if (appUpdateState.hasUpdate && info != null && info.apkDownloadUrl.isNotBlank()) {
                            Button(
                                onClick = { onOpenUpdateDownload(info.apkDownloadUrl) },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("download_app_update_button")
                            ) {
                                Text("Update Now")
                            }
                        }
                    }
                }
            }
        }

        // 6. Shortcut to Advanced Settings
        item {
            OutlinedButton(
                onClick = onOpenAdvancedSettings,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("settings_advanced_button"),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(imageVector = Icons.Filled.Tune, contentDescription = "Advanced settings", modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Advanced Settings")
                Spacer(modifier = Modifier.weight(1f))
                Icon(imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Open")
            }
        }
    }

    if (showAppLockSetupDialog) {
        AppLockSetupDialog(
            hasExistingLock = uiState.settings.hasAppLock,
            initialType = uiState.settings.appLockType,
            initialLockOnBackground = uiState.settings.appLockOnBackground,
            onDismiss = { showAppLockSetupDialog = false },
            onSave = { type, newSecret, currentSecret, lockOnBg, onError ->
                onConfigureAppLock(type, newSecret, currentSecret, lockOnBg) { result ->
                    result.onSuccess {
                        showAppLockSetupDialog = false
                    }.onFailure { err ->
                        onError(err.message ?: "Unable to save App Lock.")
                    }
                }
            }
        )
    }

    if (showAppLockDisableDialog) {
        AppLockDisableDialog(
            lockType = uiState.settings.appLockType,
            onDismiss = { showAppLockDisableDialog = false },
            onConfirmDisable = { currentSecret, onError ->
                onDisableAppLock(currentSecret) { res ->
                    when (res) {
                        is CooldownActionResult.Completed -> showAppLockDisableDialog = false
                        is CooldownActionResult.Blocked -> onError(res.reason)
                        is CooldownActionResult.Queued,
                        is CooldownActionResult.Waiting -> showAppLockDisableDialog = false
                    }
                }
            }
        )
    }
}
