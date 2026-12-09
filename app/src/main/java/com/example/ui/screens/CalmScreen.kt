package com.example.ui.screens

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.GuardDecisionEngine
import com.example.data.InstalledAppInfo
import com.example.data.LockPresetDuration
import com.example.ui.GuardUiState
import com.example.ui.components.AppPackageIcon
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFamily

private enum class CalmPickerFilter(val label: String) {
    ALL_INSTALLED("All Installed"),
    SELECTED("Selected")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CalmScreen(
    uiState: GuardUiState,
    onStartCalmMode: (durationMs: Long, preventExit: Boolean) -> Unit,
    onStopCalmMode: () -> Unit,
    onTogglePreventExit: (Boolean) -> Unit,
    onToggleAllowedApp: (packageName: String) -> Unit,
    onSetAllowedApps: (Set<String>) -> Unit,
    modifier: Modifier = Modifier
) {
    val calmActive = uiState.isCalmModeActive
    val additionsLocked = calmActive && uiState.settings.calmPreventExit
    var selectedMinutes by remember { mutableIntStateOf(30) }
    var showCustomDialog by remember { mutableStateOf(false) }
    var showAllowedPickerDialog by remember { mutableStateOf(false) }
    var pendingPreventExit by remember(uiState.settings.calmPreventExit) {
        mutableStateOf(uiState.settings.calmPreventExit)
    }

    val installedApps = remember(uiState.installedApps) {
        uiState.installedApps
            .filter { it.isInstalled }
            .sortedBy { it.appName.lowercase() }
    }

    val allowedAppItems = remember(installedApps, uiState.settings.calmAllowedPackages) {
        val installedByPkg = installedApps.associateBy { it.packageName }
        uiState.settings.calmAllowedPackages
            .map { pkg ->
                installedByPkg[pkg] ?: InstalledAppInfo(
                    packageName = pkg,
                    appName = pkg.substringAfterLast('.').replaceFirstChar(Char::uppercase),
                    isInstalled = true
                )
            }
            .sortedBy { it.appName.lowercase() }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = if (calmActive) 0.22f else 0.08f),
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                            )
                        )
                        .padding(18.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.SelfImprovement,
                                    contentDescription = "Calm Mode",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Calm Mode",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            StatusPill(
                                label = when {
                                    calmActive && uiState.settings.calmPreventExit -> "EXIT LOCKED"
                                    calmActive -> "ACTIVE"
                                    else -> "READY"
                                },
                                active = calmActive,
                                isWarning = calmActive && uiState.settings.calmPreventExit
                            )
                        }

                        if (calmActive) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = GuardDecisionEngine.formatRemainingTime(
                                            uiState.settings.calmModeUntilMs,
                                            uiState.nowMs
                                        ),
                                        style = MaterialTheme.typography.displaySmall.copy(fontFamily = JetBrainsMonoFamily),
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.testTag("calm_countdown_timer")
                                    )
                                    Text(
                                        text = "${uiState.settings.calmAllowedPackages.size} custom + essential apps allowed",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(15 to "15m", 30 to "30m", 60 to "1h", 120 to "2h", 240 to "4h").forEach { (mins, lbl) ->
                                    FilterChip(
                                        selected = selectedMinutes == mins,
                                        onClick = { selectedMinutes = mins },
                                        label = { Text(lbl) },
                                        modifier = Modifier.testTag("calm_duration_$mins")
                                    )
                                }
                                FilterChip(
                                    selected = selectedMinutes !in listOf(15, 30, 60, 120, 240),
                                    onClick = { showCustomDialog = true },
                                    label = {
                                        Text(
                                            if (selectedMinutes !in listOf(15, 30, 60, 120, 240)) "${selectedMinutes}m"
                                            else "Custom"
                                        )
                                    },
                                    modifier = Modifier.testTag("calm_duration_custom")
                                )
                            }
                        }

                        // Prevent Exit Toggle
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Lock,
                                        contentDescription = "Prevent exit",
                                        tint = if (pendingPreventExit) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "Prevent Exit",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Switch(
                                    checked = if (calmActive) uiState.settings.calmPreventExit else pendingPreventExit,
                                    onCheckedChange = { enable ->
                                        if (calmActive) {
                                            onTogglePreventExit(enable)
                                        } else {
                                            pendingPreventExit = enable
                                            onTogglePreventExit(enable)
                                        }
                                    },
                                    modifier = Modifier.testTag("calm_prevent_exit_switch")
                                )
                            }
                        }

                        if (!calmActive) {
                            Button(
                                onClick = {
                                    onStartCalmMode(
                                        selectedMinutes * LockPresetDuration.MINUTE_MS,
                                        pendingPreventExit
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("start_calm_mode_button"),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(imageVector = Icons.Filled.PlayArrow, contentDescription = "Start Calm Mode")
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Start Calm Mode (${selectedMinutes}m)")
                            }
                        } else {
                            val lockedUntilZero = uiState.settings.calmPreventExit
                            OutlinedButton(
                                onClick = onStopCalmMode,
                                enabled = !lockedUntilZero,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("stop_calm_mode_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = if (lockedUntilZero) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.error
                                    }
                                )
                            ) {
                                Icon(
                                    imageVector = if (lockedUntilZero) Icons.Filled.Lock else Icons.Filled.Stop,
                                    contentDescription = if (lockedUntilZero) "Exit locked" else "Stop Calm Mode",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    if (lockedUntilZero) {
                                        "Locked until 0 (${GuardDecisionEngine.formatRemainingTime(uiState.settings.calmModeUntilMs, uiState.nowMs)})"
                                    } else {
                                        "Leave Calm Mode"
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Allowed Apps Header + Popup Trigger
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
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Allowed Apps (${allowedAppItems.size})",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Phone & SMS stay available. Everything else is blocked.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(label = "+ PHONE & SMS", active = true)
                    }

                    FilledTonalButton(
                        onClick = { showAllowedPickerDialog = true },
                        enabled = !additionsLocked,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("calm_select_allowed_apps_button")
                    ) {
                        Icon(
                            imageVector = if (additionsLocked) Icons.Filled.Lock else Icons.Filled.Add,
                            contentDescription = "Select allowed apps",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            if (additionsLocked) {
                                "Allowed Apps Locked Until Timer Ends"
                            } else if (allowedAppItems.isEmpty()) {
                                "Add Allowed Apps"
                            } else {
                                "Edit Allowed Apps (${allowedAppItems.size})"
                            }
                        )
                    }
                }
            }
        }

        if (allowedAppItems.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No custom apps allowed yet. Tap \"Add Allowed Apps\" to pick one or multiple apps from the popup.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(allowedAppItems, key = { it.packageName }) { app ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("calm_allowed_row_${app.packageName}"),
                    shape = RoundedCornerShape(16.dp),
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
                            highlighted = true,
                            size = 40.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.appName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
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
                        IconButton(
                            onClick = { onToggleAllowedApp(app.packageName) },
                            modifier = Modifier.testTag("calm_remove_app_${app.packageName}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Remove ${app.appName}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAllowedPickerDialog) {
        CalmAllowedAppsPickerDialog(
            allInstalledApps = installedApps,
            initialSelectedPackages = uiState.settings.calmAllowedPackages,
            onDismiss = { showAllowedPickerDialog = false },
            onSaveSelection = { selectedSet ->
                onSetAllowedApps(selectedSet)
                showAllowedPickerDialog = false
            }
        )
    }

    if (showCustomDialog) {
        var minsInput by remember { mutableStateOf(selectedMinutes.toString()) }
        val parsed = minsInput.toIntOrNull()?.coerceIn(1, 720) ?: 0
        AlertDialog(
            onDismissRequest = { showCustomDialog = false },
            title = { Text("Calm Duration (Minutes)") },
            text = {
                OutlinedTextField(
                    value = minsInput,
                    onValueChange = { minsInput = it.filter(Char::isDigit).take(3) },
                    label = { Text("Minutes (1–720)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("calm_custom_minutes_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (parsed > 0) {
                            selectedMinutes = parsed
                            showCustomDialog = false
                        }
                    },
                    enabled = parsed > 0,
                    modifier = Modifier.testTag("calm_custom_confirm_button")
                ) {
                    Text("Set")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CalmAllowedAppsPickerDialog(
    allInstalledApps: List<InstalledAppInfo>,
    initialSelectedPackages: Set<String>,
    onDismiss: () -> Unit,
    onSaveSelection: (Set<String>) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(CalmPickerFilter.ALL_INSTALLED) }
    var draftSelected by remember(initialSelectedPackages) { mutableStateOf(initialSelectedPackages) }

    val filteredApps = remember(allInstalledApps, draftSelected, searchQuery, filter) {
        allInstalledApps
            .filter { app ->
                val matchesQuery = searchQuery.isBlank() ||
                    app.appName.contains(searchQuery, ignoreCase = true) ||
                    app.packageName.contains(searchQuery, ignoreCase = true)
                val matchesFilter = when (filter) {
                    CalmPickerFilter.ALL_INSTALLED -> true
                    CalmPickerFilter.SELECTED -> app.packageName in draftSelected
                }
                matchesQuery && matchesFilter
            }
            .sortedWith(
                compareByDescending<InstalledAppInfo> { it.packageName in draftSelected }
                    .thenBy { it.appName.lowercase() }
            )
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
                    Column {
                        Text(
                            text = "Select Allowed Apps",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Tap one or multiple apps to allow in Calm Mode",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_calm_allowed_picker")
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
                        .testTag("calm_picker_search_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CalmPickerFilter.entries.forEach { tab ->
                            val lbl = if (tab == CalmPickerFilter.SELECTED) {
                                "Selected (${draftSelected.size})"
                            } else {
                                tab.label
                            }
                            FilterChip(
                                selected = filter == tab,
                                onClick = { filter = tab },
                                label = { Text(lbl) },
                                modifier = Modifier.testTag("calm_picker_filter_${tab.name.lowercase()}")
                            )
                        }
                    }
                    if (draftSelected.isNotEmpty()) {
                        TextButton(
                            onClick = { draftSelected = emptySet() },
                            modifier = Modifier.testTag("calm_picker_clear_button")
                        ) {
                            Text("Clear")
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        val isChecked = app.packageName in draftSelected
                        val toggle = {
                            draftSelected = if (isChecked) {
                                draftSelected - app.packageName
                            } else {
                                draftSelected + app.packageName
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { toggle() }
                                .testTag("calm_pick_app_${app.packageName}"),
                            shape = RoundedCornerShape(14.dp),
                            color = if (isChecked) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainer
                            }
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
                                    highlighted = isChecked,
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
                                Checkbox(
                                    checked = isChecked,
                                    onCheckedChange = { toggle() }
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = { onSaveSelection(draftSelected) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1.4f)
                            .height(48.dp)
                            .testTag("calm_picker_save_button")
                    ) {
                        Text("Save (${draftSelected.size})")
                    }
                }
            }
        }
    }
}
