package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LaptopMac
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.CloudGuardEvent
import com.example.data.CloudLockedApp
import com.example.data.CloudUiState
import com.example.data.DevicePlatform
import com.example.data.LockPresetDuration
import com.example.data.SyncedDevice
import com.example.ui.CloudAccountInfo
import com.example.ui.CloudSyncStatus
import com.example.ui.components.StatusPill
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DESKTOP_PLATFORMS = listOf(
    DevicePlatform.WINDOWS,
    DevicePlatform.MACOS,
    DevicePlatform.LINUX
)

private fun desktopPresetsFor(platform: DevicePlatform): List<Pair<String, String>> = when (platform) {
    DevicePlatform.WINDOWS -> listOf(
        "Discord" to "discord.exe",
        "Steam" to "steam.exe",
        "Epic Games" to "epicgameslauncher.exe",
        "Roblox" to "robloxplayerbeta.exe",
        "Spotify" to "spotify.exe",
        "Telegram" to "telegram.exe"
    )
    DevicePlatform.MACOS -> listOf(
        "Discord" to "Discord",
        "Steam" to "steam_osx",
        "Spotify" to "Spotify",
        "Telegram" to "Telegram",
        "Slack" to "Slack",
        "Messages" to "Messages"
    )
    else -> listOf(
        "Discord" to "discord",
        "Steam" to "steam",
        "Spotify" to "spotify",
        "Telegram" to "telegram-desktop",
        "Slack" to "slack",
        "Firefox" to "firefox"
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DevicesSyncScreen(
    account: CloudAccountInfo,
    syncStatus: CloudSyncStatus,
    devicesState: CloudUiState<List<SyncedDevice>>,
    lockedAppsState: CloudUiState<List<CloudLockedApp>>,
    eventsState: CloudUiState<List<CloudGuardEvent>>,
    onSyncNow: () -> Unit,
    onRefreshPresence: () -> Unit = {},
    onSignOut: () -> Unit,
    onRemoveDevice: (SyncedDevice) -> Unit,
    onLockDesktopApp: (platform: DevicePlatform, processName: String, label: String, durationMs: Long) -> Unit,
    onUnlockDesktopApp: (platform: DevicePlatform, processName: String, label: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedDesktopPlatform by remember { mutableStateOf(DevicePlatform.WINDOWS) }
    var desktopProcessInput by remember { mutableStateOf("") }
    var desktopLabelInput by remember { mutableStateOf("") }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        onRefreshPresence()
        while (true) {
            delay(15_000L)
            nowMs = System.currentTimeMillis()
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Google Account & Live Sync Status
        item {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cloud_account_card"),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = account.displayName.firstOrNull()?.uppercase() ?: "S",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = account.displayName.ifBlank { "Google Account" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (!account.email.isNullOrBlank()) {
                                    Text(
                                        text = account.email,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = if (syncStatus.lastSyncedAtMs > 0L) {
                                        "Synced at ${formatTime(syncStatus.lastSyncedAtMs)}"
                                    } else {
                                        "Connecting to Firestore..."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        StatusPill(
                            label = if (syncStatus.isSyncing) "SYNCING" else "CLOUD ON",
                            active = syncStatus.errorMessage == null,
                            isWarning = syncStatus.errorMessage != null
                        )
                    }

                    if (syncStatus.errorMessage != null) {
                        Text(
                            text = syncStatus.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onSyncNow,
                            enabled = !syncStatus.isSyncing,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("cloud_sync_now_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = "Sync now",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Sync Now")
                        }
                        OutlinedButton(
                            onClick = onSignOut,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("google_sign_out_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = "Sign out",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Sign Out")
                        }
                    }
                }
            }
        }

        // 2. Linked Devices (Android, Chrome Extension, Windows PC)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.CloudSync,
                                contentDescription = "Linked devices",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Linked Devices",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        val devicesList = (devicesState as? CloudUiState.Success)?.data.orEmpty()
                        val onlineCount = devicesList.count {
                            it.id == syncStatus.currentDeviceId || it.isOnline(nowMs)
                        }
                        StatusPill(
                            label = "$onlineCount ONLINE • ${devicesList.size} LINKED",
                            active = onlineCount > 0
                        )
                    }

                    when (devicesState) {
                        CloudUiState.Loading -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Text("Loading linked devices...", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        is CloudUiState.Error -> {
                            Text(
                                text = devicesState.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        is CloudUiState.Success -> {
                            if (devicesState.data.isEmpty()) {
                                Text(
                                    text = "No linked devices yet. Sign in on Chrome, Windows, macOS, or Linux with the same Google account to sync automatically.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                devicesState.data.forEach { device ->
                                    val isCurrent = device.id == syncStatus.currentDeviceId
                                    val platform = device.resolvedPlatform()
                                    val platformIcon = when (platform) {
                                        DevicePlatform.ANDROID -> Icons.Filled.PhoneAndroid
                                        DevicePlatform.CHROME_EXTENSION -> Icons.Filled.Language
                                        DevicePlatform.WINDOWS -> Icons.Filled.DesktopWindows
                                        DevicePlatform.MACOS -> Icons.Filled.LaptopMac
                                        DevicePlatform.LINUX -> Icons.Filled.Computer
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(16.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                imageVector = platformIcon,
                                                contentDescription = platform.label,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                val isOnline = isCurrent || device.isOnline(nowMs)
                                                Text(
                                                    text = if (isCurrent) "${device.deviceName} (This device)" else device.deviceName,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${platform.label} • ${if (isOnline) "Online" else "Offline"} • ${formatRelativeTime(device.lastSeenMs, nowMs)} • Shield ${if (device.shieldActive) "ON" else "OFF"}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            StatusPill(
                                                label = if (isCurrent || device.isOnline(nowMs)) "ONLINE" else "OFFLINE",
                                                active = isCurrent || device.isOnline(nowMs),
                                                isWarning = !(isCurrent || device.isOnline(nowMs))
                                            )
                                            if (!isCurrent) {
                                                IconButton(
                                                    onClick = { onRemoveDevice(device) },
                                                    modifier = Modifier.testTag("remove_device_${device.id}")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.DeleteOutline,
                                                        contentDescription = "Remove ${device.deviceName}",
                                                        tint = MaterialTheme.colorScheme.error
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. Remote Desktop App Blocker (Windows, macOS & Linux — Synced via Firestore)
        item {
            val allDesktopApps = (lockedAppsState as? CloudUiState.Success)?.data
                ?.filter { it.resolvedPlatform().isDesktop }
                .orEmpty()
            val selectedPlatformApps = allDesktopApps.filter { it.resolvedPlatform() == selectedDesktopPlatform }
            val presets = desktopPresetsFor(selectedDesktopPlatform)

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.DesktopWindows,
                            contentDescription = "Desktop app blocker",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Desktop App Blocks",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Lock Windows, macOS, or Linux apps remotely — enforced by the AmarGuard Desktop app.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DESKTOP_PLATFORMS.forEach { platform ->
                            FilterChip(
                                selected = selectedDesktopPlatform == platform,
                                onClick = { selectedDesktopPlatform = platform },
                                label = { Text(platform.label) },
                                modifier = Modifier.testTag("desktop_platform_${platform.name.lowercase()}")
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.forEach { (label, proc) ->
                            val alreadyLocked = selectedPlatformApps.any { it.appIdentifier.equals(proc, ignoreCase = true) }
                            AssistChip(
                                onClick = {
                                    if (!alreadyLocked) {
                                        onLockDesktopApp(selectedDesktopPlatform, proc, label, LockPresetDuration.DAY_MS)
                                    }
                                },
                                label = { Text(if (alreadyLocked) "$label (Locked)" else "+ $label") },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (alreadyLocked) Icons.Filled.Lock else Icons.Filled.Add,
                                        contentDescription = label,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                modifier = Modifier.testTag("desktop_preset_${selectedDesktopPlatform.name.lowercase()}_${label.lowercase()}")
                            )
                        }
                    }

                    val placeholderHint = when (selectedDesktopPlatform) {
                        DevicePlatform.WINDOWS -> "Executable (e.g. steam.exe)"
                        DevicePlatform.MACOS -> "App / Process (e.g. Discord)"
                        else -> "Process name (e.g. steam)"
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = desktopProcessInput,
                            onValueChange = { desktopProcessInput = it },
                            label = { Text(placeholderHint) },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("desktop_process_input")
                        )
                        Button(
                            onClick = {
                                if (desktopProcessInput.isNotBlank()) {
                                    onLockDesktopApp(
                                        selectedDesktopPlatform,
                                        desktopProcessInput,
                                        desktopLabelInput,
                                        LockPresetDuration.DAY_MS
                                    )
                                    desktopProcessInput = ""
                                    desktopLabelInput = ""
                                }
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("add_desktop_app_lock_button")
                        ) {
                            Text("Lock")
                        }
                    }

                    if (allDesktopApps.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            allDesktopApps.forEach { app ->
                                val appPlatform = app.resolvedPlatform()
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = app.appName,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "${appPlatform.label} • ${app.appIdentifier}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = { onUnlockDesktopApp(appPlatform, app.appIdentifier, app.appName) },
                                            modifier = Modifier.testTag("unlock_desktop_${app.id}")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.DeleteOutline,
                                                contentDescription = "Unlock ${app.appName}",
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Chrome Extension & Desktop (Windows, macOS, Linux) Companion Setup Cards
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.CloudDone,
                            contentDescription = "Desktop & Browser Companions",
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Use AmarGuard Everywhere",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    CompanionSetupCard(
                        icon = Icons.Filled.Language,
                        title = "Google Chrome Extension",
                        steps = "Download AmarGuard-Chrome-Extension.zip from GitHub Releases (or install from Chrome Web Store), load in chrome://extensions, and sign in with ${account.email ?: "your Google account"} to sync blocked sites, keywords, YouTube Shorts, and Reels."
                    )

                    CompanionSetupCard(
                        icon = Icons.Filled.DesktopWindows,
                        title = "Windows, macOS & Linux Desktop Apps",
                        steps = "Download the installer for Windows (.exe), macOS (.dmg), or Linux (.AppImage / .deb) from GitHub Releases — or run from /desktop-app — and sign in with your Google account to sync desktop app locks, Calm Mode, and system website blocking."
                    )
                }
            }
        }

        // 5. Cross-Device Recent Activity
        item {
            val events = (eventsState as? CloudUiState.Success)?.data.orEmpty().take(8)
            if (events.isNotEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Cross-Device Activity",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        events.forEach { evt ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = evt.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = "${evt.deviceName} • ${evt.detail}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = formatTime(evt.timestampMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompanionSetupCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    steps: String
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = steps,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return "just now"
    return SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(timestampMs))
}

private fun formatRelativeTime(timestampMs: Long, nowMs: Long): String {
    if (timestampMs <= 0L) return "just now"
    val diffSec = ((nowMs - timestampMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 45L -> "Just now"
        diffSec < 3600L -> "${diffSec / 60L}m ago"
        diffSec < 86400L -> "${diffSec / 3600L}h ago"
        else -> formatTime(timestampMs)
    }
}
