package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.VpnLock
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.GuardDecisionEngine
import com.example.ui.GuardUiState
import com.example.ui.components.DurationPickerDialog
import com.example.ui.components.PermissionRowItem
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFamily

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    uiState: GuardUiState,
    onRequestAccessibility: () -> Unit,
    onRequestDeviceAdmin: () -> Unit,
    onRequestOverlay: () -> Unit,
    onToggleVpn: (Boolean) -> Unit,
    onRequestNotifications: () -> Unit,
    onEngageUrgeShield: (Long) -> Unit,
    onInstantCooldown: () -> Unit,
    onUpdateWarningThreshold: (Int) -> Unit,
    onUpdateLockdownMinutes: (Int) -> Unit,
    onOpenAppLocker: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showUrgeDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Hero Fortress Banner
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Image(
                        painter = painterResource(id = R.drawable.img_guard_hero_1796761353311),
                        contentDescription = "SelfGuard digital fortress banner",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp),
                        contentScale = ContentScale.Crop
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color(0x99090D16),
                                        Color(0xE6090D16)
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StatusPill(
                                label = if (uiState.permissions.coreShieldsReady) "SHIELD ARMED" else "SETUP NEEDED",
                                active = uiState.permissions.coreShieldsReady,
                                isWarning = !uiState.permissions.coreShieldsReady
                            )
                            Text(
                                text = "${uiState.permissions.grantedCount}/5 PERMS",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFCBD5E1)
                            )
                        }

                        Text(
                            text = if (uiState.isMasterLocked) {
                                "Strict Commitment Active"
                            } else {
                                "SelfGuard Fortress"
                            },
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            text = if (uiState.isMasterLocked) {
                                "Remaining: ${GuardDecisionEngine.formatRemainingTime(uiState.settings.masterLockUntilMs, uiState.nowMs)}"
                            } else {
                                "${uiState.activeLockedAppCount} locked apps • ${uiState.settings.totalBlocksCount} blocks enforced"
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = if (uiState.isMasterLocked) JetBrainsMonoFamily else MaterialTheme.typography.bodyMedium.fontFamily
                            ),
                            color = Color(0xFF8EF8CE)
                        )

                        Spacer(modifier = Modifier.height(4.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { showUrgeDialog = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("engage_urge_shield_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Bolt,
                                    contentDescription = "Urge shield",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Urge Shield")
                            }

                            OutlinedButton(
                                onClick = onOpenAppLocker,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("quick_lock_apps_button"),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, Color(0xFF475569)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = "Lock apps",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Lock Apps")
                            }
                        }
                    }
                }
            }
        }

        // 2. Warning Meter & Auto Phone Lockdown Card
        item {
            val warningProgress = (uiState.settings.warningCount.toFloat() /
                uiState.settings.warningThreshold.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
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
                            Text(
                                text = "Warning & Auto-Lockdown",
                                style = MaterialTheme.typography.titleLarge
                            )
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

                    Text(
                        text = "Exceeding ${uiState.settings.warningThreshold} warnings automatically locks your phone for ${uiState.settings.lockdownDurationMinutes} minutes using Device Admin + Overlay 1.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text(
                        text = "Warning Limit",
                        style = MaterialTheme.typography.labelLarge
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(2, 3, 5, 7, 10).forEach { limit ->
                            FilterChip(
                                selected = uiState.settings.warningThreshold == limit,
                                onClick = { onUpdateWarningThreshold(limit) },
                                label = { Text("$limit warns") },
                                modifier = Modifier.testTag("warn_limit_$limit")
                            )
                        }
                    }

                    Text(
                        text = "Penalty Phone Lock Duration",
                        style = MaterialTheme.typography.labelLarge
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(1, 3, 5, 10, 15).forEach { mins ->
                            FilterChip(
                                selected = uiState.settings.lockdownDurationMinutes == mins,
                                onClick = { onUpdateLockdownMinutes(mins) },
                                label = { Text("${mins}m lock") },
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
                            contentDescription = "Instant cooldown lock",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Lock Phone Now (${uiState.settings.lockdownDurationMinutes}m Cool-Down)")
                    }
                }
            }
        }

        // 3. Core System Permissions Matrix
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Security,
                            contentDescription = "System permissions",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Guard Permissions",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }

                    Text(
                        text = "Grant these Android system protections so SelfGuard auto-starts after reboot, blocks apps with top-priority overlay, and prevents uninstalling.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    PermissionRowItem(
                        title = "Accessibility Shield",
                        subtitle = "Detects locked apps, Shorts/Reels, browser URLs & Settings tamper",
                        icon = Icons.Outlined.AccessibilityNew,
                        granted = uiState.permissions.accessibilityEnabled,
                        tag = "perm_accessibility_row",
                        onClick = onRequestAccessibility
                    )

                    PermissionRowItem(
                        title = "App Overlay Priority 1",
                        subtitle = "Draws full-screen block above all apps & floating windows",
                        icon = Icons.Filled.Layers,
                        granted = uiState.permissions.overlayEnabled,
                        tag = "perm_overlay_row",
                        onClick = onRequestOverlay
                    )

                    PermissionRowItem(
                        title = "Device Admin Protection",
                        subtitle = "Prevents easy uninstall, auto-starts on boot & enforces 5m phone lock",
                        icon = Icons.Filled.AdminPanelSettings,
                        granted = uiState.permissions.deviceAdminEnabled,
                        tag = "perm_admin_row",
                        onClick = onRequestDeviceAdmin
                    )

                    PermissionRowItem(
                        title = "Local DNS & IP VPN Shield",
                        subtitle = "Filters blocked websites & IP addresses system-wide on device",
                        icon = Icons.Filled.VpnLock,
                        granted = uiState.settings.vpnFilterEnabled && uiState.permissions.vpnPrepared,
                        tag = "perm_vpn_row",
                        onClick = { onToggleVpn(!uiState.settings.vpnFilterEnabled) }
                    )

                    PermissionRowItem(
                        title = "Guard Notifications",
                        subtitle = "Persistent lock timer & warning threshold alerts",
                        icon = Icons.Filled.NotificationsActive,
                        granted = uiState.permissions.notificationsGranted,
                        tag = "perm_notifications_row",
                        onClick = onRequestNotifications
                    )
                }
            }
        }

        // 4. Quick Stats Footer
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MetricTile(
                    label = "Total Blocks",
                    value = uiState.settings.totalBlocksCount.toString(),
                    icon = Icons.Filled.Shield,
                    modifier = Modifier.weight(1f)
                )
                MetricTile(
                    label = "Lockdowns",
                    value = uiState.settings.totalLockdownsTriggered.toString(),
                    icon = Icons.Filled.Lock,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (showUrgeDialog) {
        DurationPickerDialog(
            title = "Engage Urge Shield",
            subtitle = "Immediately locks TikTok, Instagram, Facebook, YouTube, X, Reddit, Snapchat, Shorts/Reels, and Settings anti-tamper for your chosen commitment.",
            showStrictOptions = false,
            confirmLabel = "Engage Lock Now",
            onDismiss = { showUrgeDialog = false },
            onConfirm = { durationMs, _, _ ->
                showUrgeDialog = false
                onEngageUrgeShield(durationMs)
            }
        )
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.primary
            )
            Column {
                Text(
                    text = value,
                    style = MaterialTheme.typography.headlineSmall.copy(fontFamily = JetBrainsMonoFamily),
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
