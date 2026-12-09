package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.GuardDecisionEngine
import com.example.data.InstalledAppInfo
import com.example.data.LockedAppEntity
import com.example.data.PendingActionType
import com.example.data.PendingChangeEntity
import com.example.ui.GuardUiState
import com.example.ui.components.AppPackageIcon
import com.example.ui.components.DurationPickerDialog
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFamily

private enum class PickerFilter(val label: String) {
    INSTALLED("Installed"),
    PREBLOCK("Pre-Block"),
    ALL("All")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppLockerScreen(
    uiState: GuardUiState,
    onLockApp: (packageName: String, appName: String, durationMs: Long, strict: Boolean, persist: Boolean, cooldownMinutes: Int) -> Unit,
    onUnlockApp: (packageName: String, appName: String) -> Unit,
    onConfirmPendingChange: (PendingChangeEntity) -> Unit,
    onCancelPendingChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showNewAppPicker by remember { mutableStateOf(false) }
    var pendingDurationTarget by remember { mutableStateOf<InstalledAppInfo?>(null) }

    val pendingByPkg = remember(uiState.pendingChanges) {
        uiState.pendingChanges
            .filter { it.actionType == PendingActionType.UNLOCK_APP }
            .associateBy { it.targetKey }
    }

    val installedPkgSet = remember(uiState.installedApps) {
        uiState.installedApps.filter { it.isInstalled }.map { it.packageName }.toSet()
    }

    val lockedList = remember(uiState.lockedApps, uiState.nowMs) {
        uiState.lockedApps
            .filter { GuardDecisionEngine.isAppActivelyLocked(it, uiState.nowMs) }
            .sortedBy { it.appName.lowercase() }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (lockedList.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = "No locked apps",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = "No apps locked yet",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Button(
                        onClick = { showNewAppPicker = true },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("empty_new_app_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = "Add new app lock",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("New App")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 92.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Locked Apps (${lockedList.size})",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        StatusPill(label = "STRICT GUARD", active = true)
                    }
                }

                items(lockedList, key = { it.packageName }) { lockEntity ->
                    val isInstalled = lockEntity.packageName in installedPkgSet
                    val pendingCooldown = pendingByPkg[lockEntity.packageName]
                    LockedAppRowCard(
                        lockEntity = lockEntity,
                        isInstalled = isInstalled,
                        nowMs = uiState.nowMs,
                        canUnlock = GuardDecisionEngine.canUnlockOrModifyApp(lockEntity, uiState.settings, uiState.nowMs),
                        pendingCooldown = pendingCooldown,
                        onExtendClick = {
                            pendingDurationTarget = InstalledAppInfo(
                                packageName = lockEntity.packageName,
                                appName = lockEntity.appName,
                                isInstalled = isInstalled
                            )
                        },
                        onUnlockClick = { onUnlockApp(lockEntity.packageName, lockEntity.appName) },
                        onConfirmPending = { pendingCooldown?.let(onConfirmPendingChange) },
                        onCancelPending = { pendingCooldown?.let { onCancelPendingChange(it.id) } }
                    )
                }
            }

            ExtendedFloatingActionButton(
                onClick = { showNewAppPicker = true },
                icon = {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Lock new app"
                    )
                },
                text = { Text("New App") },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .testTag("new_app_block_button")
            )
        }
    }

    if (showNewAppPicker) {
        val lockedPkgSet = remember(lockedList) { lockedList.map { it.packageName }.toSet() }
        NewAppPickerDialog(
            allApps = uiState.installedApps,
            lockedPkgSet = lockedPkgSet,
            onDismiss = { showNewAppPicker = false },
            onSelectApp = { app ->
                showNewAppPicker = false
                pendingDurationTarget = app
            }
        )
    }

    pendingDurationTarget?.let { target ->
        DurationPickerDialog(
            title = "Lock ${target.appName}",
            showStrictOptions = true,
            confirmLabel = "Lock App",
            onDismiss = { pendingDurationTarget = null },
            onConfirm = { durationMs, strict, persist, cooldownMinutes ->
                pendingDurationTarget = null
                onLockApp(target.packageName, target.appName, durationMs, strict, persist, cooldownMinutes)
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LockedAppRowCard(
    lockEntity: LockedAppEntity,
    isInstalled: Boolean,
    nowMs: Long,
    canUnlock: Boolean,
    pendingCooldown: PendingChangeEntity?,
    onExtendClick: () -> Unit,
    onUnlockClick: () -> Unit,
    onConfirmPending: () -> Unit,
    onCancelPending: () -> Unit
) {
    val effectiveCooldownMins = lockEntity.unlockCooldownMinutes
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("app_card_${lockEntity.packageName}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppPackageIcon(
                    packageName = lockEntity.packageName,
                    appName = lockEntity.appName,
                    highlighted = true,
                    size = 46.dp
                )

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = lockEntity.appName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = lockEntity.packageName,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        StatusPill(
                            label = GuardDecisionEngine.formatRemainingTime(lockEntity.lockedUntilMs, nowMs),
                            active = true
                        )
                        if (lockEntity.isStrictLocked) {
                            StatusPill(label = "STRICT", active = false)
                        }
                        if (!isInstalled) {
                            StatusPill(label = "PRE-BLOCK", active = false)
                        }
                        if (effectiveCooldownMins > 0) {
                            StatusPill(label = "${effectiveCooldownMins}m WAIT", active = false)
                        }
                        if (lockEntity.attemptCount > 0) {
                            StatusPill(label = "${lockEntity.attemptCount} BLOCKS", active = false, isWarning = true)
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (canUnlock && pendingCooldown == null) {
                        OutlinedButton(
                            onClick = onUnlockClick,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("unlock_app_${lockEntity.packageName}"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.LockOpen,
                                contentDescription = "Unlock ${lockEntity.appName}",
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Button(
                        onClick = onExtendClick,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("extend_app_${lockEntity.packageName}"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "Extend ${lockEntity.appName}",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Extend")
                    }
                }
            }

            if (pendingCooldown != null) {
                val ready = nowMs >= pendingCooldown.readyAtMs
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.HourglassTop,
                            contentDescription = "Unlock cooldown",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (ready) {
                                "Cooldown complete"
                            } else {
                                "Cooldown: ${GuardDecisionEngine.formatRemainingTime(pendingCooldown.readyAtMs, nowMs)}"
                            },
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                            modifier = Modifier.weight(1f)
                        )
                        if (ready) {
                            Button(
                                onClick = onConfirmPending,
                                modifier = Modifier
                                    .height(38.dp)
                                    .testTag("confirm_unlock_${lockEntity.packageName}"),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Unlock")
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                        }
                        IconButton(
                            onClick = onCancelPending,
                            modifier = Modifier.testTag("cancel_unlock_${lockEntity.packageName}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Cancel unlock cooldown"
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewAppPickerDialog(
    allApps: List<InstalledAppInfo>,
    lockedPkgSet: Set<String>,
    onDismiss: () -> Unit,
    onSelectApp: (InstalledAppInfo) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(PickerFilter.INSTALLED) }

    val availableApps = remember(allApps, lockedPkgSet, searchQuery, filter) {
        allApps.filter { app ->
            val notLocked = app.packageName !in lockedPkgSet
            val matchesQuery = searchQuery.isBlank() ||
                app.appName.contains(searchQuery, ignoreCase = true) ||
                app.packageName.contains(searchQuery, ignoreCase = true)
            val matchesFilter = when (filter) {
                PickerFilter.INSTALLED -> app.isInstalled
                PickerFilter.PREBLOCK -> !app.isInstalled
                PickerFilter.ALL -> true
            }
            notLocked && matchesQuery && matchesFilter
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxHeight(0.84f),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Select App to Lock",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_new_app_picker")
                    ) {
                        Icon(imageVector = Icons.Filled.Close, contentDescription = "Close picker")
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search name or package...") },
                    leadingIcon = { Icon(imageVector = Icons.Filled.Search, contentDescription = "Search apps") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("picker_app_search_input")
                )

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PickerFilter.entries.forEach { tab ->
                        FilterChip(
                            selected = filter == tab,
                            onClick = { filter = tab },
                            label = { Text(tab.label) },
                            modifier = Modifier.testTag("picker_filter_${tab.name.lowercase()}")
                        )
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(availableApps, key = { it.packageName }) { app ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectApp(app) }
                                .testTag("pick_app_${app.packageName}"),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AppPackageIcon(
                                    packageName = app.packageName,
                                    appName = app.appName,
                                    size = 40.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.appName,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = app.packageName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (!app.isInstalled) {
                                    StatusPill(label = "PRE-BLOCK", active = false)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
