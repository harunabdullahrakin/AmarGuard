package com.example.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material.icons.outlined.AccessibilityNew
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.service.GuardPermissionStatus
import com.example.ui.components.PermissionRowItem
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun PermissionGateScreen(
    permissions: GuardPermissionStatus,
    onRequestDeviceAdmin: () -> Unit,
    onRequestOverlay: () -> Unit,
    onRequestAccessibility: () -> Unit,
    onRequestVpn: () -> Unit,
    onRequestNotifications: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalSteps = 5
    val granted = permissions.grantedCount
    val progress = (granted.toFloat() / totalSteps.toFloat()).coerceIn(0f, 1f)

    val nextAction: Pair<String, () -> Unit> = when {
        !permissions.deviceAdminEnabled -> "Step 1: Grant Device Admin" to onRequestDeviceAdmin
        !permissions.overlayEnabled -> "Step 2: Grant Overlay Priority 1" to onRequestOverlay
        !permissions.accessibilityEnabled -> "Step 3: Enable Accessibility Shield" to onRequestAccessibility
        !permissions.vpnPrepared -> "Step 4: Allow DNS & IP VPN Shield" to onRequestVpn
        else -> "Step 5: Allow Guard Notifications" to onRequestNotifications
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing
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
                    .widthIn(max = 720.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Image(
                                        painter = painterResource(id = R.drawable.img_lockdown_crest_1796761351780),
                                        contentDescription = "SelfGuard shield setup",
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(14.dp)),
                                        contentScale = ContentScale.Crop
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column {
                                        Text(
                                            text = "Required Shield Setup",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "All permissions are required before use",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                StatusPill(
                                    label = "$granted/$totalSteps",
                                    active = granted == totalSteps,
                                    isWarning = granted < totalSteps
                                )
                            }

                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(100.dp)),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                            )

                            Text(
                                text = "SelfGuard enforces strict app locking, uninstall prevention, Settings tamper protection, reboot auto-start, and web/IP blocking. Grant every permission below to unlock the control panel.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            Button(
                                onClick = nextAction.second,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("grant_next_permission_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Security,
                                    contentDescription = "Grant next permission",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = nextAction.first,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }

                item {
                    Text(
                        text = "MANDATORY SYSTEM PERMISSIONS",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                item {
                    PermissionRowItem(
                        title = "1. Device Admin App",
                        subtitle = "Blocks uninstalling SelfGuard, enables auto-start on restart, and powers the 5m penalty lock",
                        icon = Icons.Filled.AdminPanelSettings,
                        granted = permissions.deviceAdminEnabled,
                        tag = "gate_perm_admin",
                        onClick = onRequestDeviceAdmin
                    )
                }

                item {
                    PermissionRowItem(
                        title = "2. App Overlay Priority 1",
                        subtitle = "Draws full-screen lock overlays above all other apps and floating windows",
                        icon = Icons.Filled.Layers,
                        granted = permissions.overlayEnabled,
                        tag = "gate_perm_overlay",
                        onClick = onRequestOverlay
                    )
                }

                item {
                    PermissionRowItem(
                        title = "3. Accessibility Shield Service",
                        subtitle = "Blocks locked apps, Shorts/Reels, browser URLs, Settings viewing & Power menu",
                        icon = Icons.Outlined.AccessibilityNew,
                        granted = permissions.accessibilityEnabled,
                        tag = "gate_perm_accessibility",
                        onClick = onRequestAccessibility
                    )
                }

                item {
                    PermissionRowItem(
                        title = "4. Local DNS & IP VPN Shield",
                        subtitle = "Filters blocked websites and IP addresses on-device",
                        icon = Icons.Filled.VpnLock,
                        granted = permissions.vpnPrepared,
                        tag = "gate_perm_vpn",
                        onClick = onRequestVpn
                    )
                }

                item {
                    PermissionRowItem(
                        title = "5. Guard Notifications",
                        subtitle = "Shows persistent protection status and warning lockdown alerts",
                        icon = Icons.Filled.NotificationsActive,
                        granted = permissions.notificationsGranted,
                        tag = "gate_perm_notifications",
                        onClick = onRequestNotifications
                    )
                }
            }
        }
    }
}
