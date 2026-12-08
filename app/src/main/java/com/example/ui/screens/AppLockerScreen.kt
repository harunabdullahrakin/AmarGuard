package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.GuardDecisionEngine
import com.example.data.InstalledAppInfo
import com.example.data.LockedAppEntity
import com.example.ui.GuardUiState
import com.example.ui.components.DurationPickerDialog
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFamily

private enum class AppFilterTab(val label: String) {
    ALL("All"),
    LOCKED("Locked"),
    INSTALLED("Installed"),
    PREBLOCK("Uninstalled / Pre-Block")
}

@Composable
fun AppLockerScreen(
    uiState: GuardUiState,
    onLockApp: (packageName: String, appName: String, durationMs: Long, strict: Boolean, persist: Boolean) -> Unit,
    onUnlockApp: (packageName: String, appName: String) -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(AppFilterTab.ALL) }
    var pendingAppTarget by remember { mutableStateOf<InstalledAppInfo?>(null) }

    val mergedApps = remember(uiState.installedApps, uiState.lockedApps) {
        val byPkg = LinkedHashMap<String, InstalledAppInfo>()
        uiState.installedApps.forEach { byPkg[it.packageName] = it }
        uiState.lockedApps.forEach { locked ->
            if (!byPkg.containsKey(locked.packageName)) {
                byPkg[locked.packageName] = InstalledAppInfo(
                    packageName = locked.packageName,
                    appName = locked.appName,
                    isInstalled = false,
                    isSystemCategoryHint = "Pre-Blocked"
                )
            }
        }
        byPkg.values.toList()
    }

    val filteredApps = remember(mergedApps, uiState.lockedAppMap, searchQuery, selectedFilter, uiState.nowMs) {
        mergedApps.filter { app ->
            val lockEntity = uiState.lockedAppMap[app.packageName]
            val isLockedNow = lockEntity != null && GuardDecisionEngine.isAppActivelyLocked(lockEntity, uiState.nowMs)
            val matchesQuery = searchQuery.isBlank() ||
                app.appName.contains(searchQuery, ignoreCase = true) ||
                app.packageName.contains(searchQuery, ignoreCase = true)
            val matchesTab = when (selectedFilter) {
                AppFilterTab.ALL -> true
                AppFilterTab.LOCKED -> isLockedNow
                AppFilterTab.INSTALLED -> app.isInstalled
                AppFilterTab.PREBLOCK -> !app.isInstalled
            }
            matchesQuery && matchesTab
        }.sortedWith(
            compareByDescending<InstalledAppInfo> {
                val e = uiState.lockedAppMap[it.packageName]
                e != null && GuardDecisionEngine.isAppActivelyLocked(e, uiState.nowMs)
            }.thenBy { it.appName.lowercase() }
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search installed or uninstalled apps...") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = "Search apps"
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("app_search_input")
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(AppFilterTab.entries) { tab ->
                    FilterChip(
                        selected = selectedFilter == tab,
                        onClick = { selectedFilter = tab },
                        label = { Text(tab.label) },
                        modifier = Modifier.testTag("app_filter_${tab.name.lowercase()}")
                    )
                }
            }
        }

        if (uiState.isLoadingApps && mergedApps.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (filteredApps.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Filled.Apps,
                        contentDescription = "No apps found",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "No matching apps found",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Adjust your search or filter to lock installed or pre-blocked apps.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredApps, key = { it.packageName }) { app ->
                    val lockEntity = uiState.lockedAppMap[app.packageName]
                    AppLockRowCard(
                        app = app,
                        lockEntity = lockEntity,
                        nowMs = uiState.nowMs,
                        canUnlock = lockEntity == null ||
                            GuardDecisionEngine.canUnlockOrModifyApp(lockEntity, uiState.settings, uiState.nowMs),
                        onLockOrExtendClick = { pendingAppTarget = app },
                        onUnlockClick = { onUnlockApp(app.packageName, app.appName) }
                    )
                }
            }
        }
    }

    pendingAppTarget?.let { target ->
        DurationPickerDialog(
            title = "Lock ${target.appName}",
            subtitle = "Choose 1, 2, 7, 8, 30 days or a custom duration. Strict lock cannot be shortened or removed early.",
            showStrictOptions = true,
            confirmLabel = "Activate Lock",
            onDismiss = { pendingAppTarget = null },
            onConfirm = { durationMs, strict, persist ->
                pendingAppTarget = null
                onLockApp(target.packageName, target.appName, durationMs, strict, persist)
            }
        )
    }
}

@Composable
private fun AppLockRowCard(
    app: InstalledAppInfo,
    lockEntity: LockedAppEntity?,
    nowMs: Long,
    canUnlock: Boolean,
    onLockOrExtendClick: () -> Unit,
    onUnlockClick: () -> Unit
) {
    val isLocked = lockEntity != null && GuardDecisionEngine.isAppActivelyLocked(lockEntity, nowMs)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("app_card_${app.packageName}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isLocked) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = CircleShape,
                color = if (isLocked) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = app.appName.take(1).uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isLocked) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = app.appName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!app.isInstalled) {
                        StatusPill(label = "PRE-BLOCK", active = false)
                    }
                }
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (isLocked && lockEntity != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatusPill(
                            label = GuardDecisionEngine.formatRemainingTime(lockEntity.lockedUntilMs, nowMs),
                            active = true
                        )
                        if (lockEntity.attemptCount > 0) {
                            Text(
                                text = "${lockEntity.attemptCount} blocks",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            if (isLocked) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (canUnlock) {
                        OutlinedButton(
                            onClick = onUnlockClick,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("unlock_app_${app.packageName}"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.LockOpen,
                                contentDescription = "Unlock ${app.appName}",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Button(
                        onClick = onLockOrExtendClick,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("extend_app_${app.packageName}"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "Extend lock for ${app.appName}",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Extend")
                    }
                }
            } else {
                Button(
                    onClick = onLockOrExtendClick,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("lock_app_${app.packageName}"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = "Lock ${app.appName}",
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Lock")
                }
            }
        }
    }
}
