package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AppBlocking
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.PublicOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.GuardDecisionEngine
import com.example.data.GuardSettingsState
import com.example.data.PendingChangeEntity
import com.example.ui.GuardUiState
import com.example.ui.components.PendingChangesCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun DashboardScreen(
    uiState: GuardUiState,
    onToggleMasterShield: (Boolean) -> Unit,
    onRequestDeviceAdmin: () -> Unit,
    onUpdateSetting: (settingKey: String, label: String, transform: (GuardSettingsState) -> GuardSettingsState) -> Unit,
    onCheckInStreak: () -> Unit,
    onResetStreak: () -> Unit,
    onSaveAccountabilityPartner: (name: String, contact: String) -> Unit,
    onOpenAdvancedSettings: () -> Unit,
    onConfirmPendingChange: (PendingChangeEntity) -> Unit,
    onCancelPendingChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showPartnerDialog by remember { mutableStateOf(false) }
    var showResetStreakDialog by remember { mutableStateOf(false) }
    var expandAffirmationCard by remember { mutableStateOf(false) }
    var affirmationOffset by remember { mutableIntStateOf(0) }

    val shieldOn = uiState.settings.shieldEnabled
    val streakDays = GuardDecisionEngine.computeStreakDays(uiState.settings.streakStartMs, uiState.nowMs)
    val streakFormatted = GuardDecisionEngine.formatStreakDuration(uiState.settings.streakStartMs, uiState.nowMs)
    val bestDays = maxOf(uiState.settings.bestStreakDays, streakDays)
    val todayKey = GuardDecisionEngine.currentDayKey(uiState.nowMs)
    val checkedInToday = uiState.settings.lastCheckInDayKey == todayKey
    val currentAffirmation = GuardDecisionEngine.affirmationForToday(uiState.nowMs, affirmationOffset)

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Cartoonish Mascot Logo + Big ON/OFF Button + "SelfGuard is switched ON/OFF"
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    MaterialTheme.colorScheme.primary.copy(alpha = if (shieldOn) 0.18f else 0.04f),
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                )
                            )
                        )
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            border = BorderStroke(
                                width = 3.dp,
                                color = if (shieldOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier.size(124.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_selfguard_app_icon),
                                contentDescription = "AmarGuard mascot logo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                            )
                        }

                        Button(
                            onClick = { onToggleMasterShield(!shieldOn) },
                            modifier = Modifier
                                .height(50.dp)
                                .testTag("master_shield_toggle_button"),
                            shape = RoundedCornerShape(100.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (shieldOn) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.errorContainer
                                },
                                contentColor = if (shieldOn) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                }
                            )
                        ) {
                            Icon(
                                imageVector = if (shieldOn) Icons.Filled.Lock else Icons.Filled.PowerSettingsNew,
                                contentDescription = if (shieldOn) "Shield ON" else "Shield OFF",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (shieldOn) "ON" else "OFF",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }

                        Text(
                            text = if (shieldOn) "AmarGuard is switched ON" else "AmarGuard is switched OFF",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (shieldOn) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.testTag("shield_status_label")
                        )
                    }
                }
            }
        }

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

        // 2. Clean Streak Card
        item {
            val milestoneTarget = when {
                streakDays < 7 -> 7
                streakDays < 30 -> 30
                streakDays < 90 -> 90
                else -> 365
            }
            val streakProgress = (streakDays.toFloat() / milestoneTarget.toFloat()).coerceIn(0.04f, 1f)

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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(42.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.LocalFireDepartment,
                                        contentDescription = "Clean streak",
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = "Clean Streak",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = streakFormatted,
                                    style = MaterialTheme.typography.headlineSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.testTag("home_streak_value")
                                )
                            }
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            StatusPill(label = "BEST ${bestDays}D", active = bestDays > 0)
                            TextButton(
                                onClick = { showResetStreakDialog = true },
                                modifier = Modifier.testTag("reset_streak_button")
                            ) {
                                Text("Reset", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    LinearProgressIndicator(
                        progress = { streakProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(100.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Day ${streakDays + 1} • Goal ${milestoneTarget}d",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = onCheckInStreak,
                            enabled = !checkedInToday,
                            modifier = Modifier
                                .height(40.dp)
                                .testTag("streak_checkin_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            if (checkedInToday) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = "Checked in",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Checked In")
                            } else {
                                Text("Check In")
                            }
                        }
                    }
                }
            }
        }

        // 3. Separate Section Card for Core Self-Guard Features
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val preventUninstallOn = uiState.permissions.deviceAdminEnabled && uiState.settings.antiSettingsView
                    QuickFeatureSwitchRow(
                        title = "Prevent Uninstall",
                        icon = Icons.Filled.AdminPanelSettings,
                        checked = preventUninstallOn,
                        tag = "home_toggle_prevent_uninstall",
                        onCheckedChange = { enable ->
                            if (enable && !uiState.permissions.deviceAdminEnabled) {
                                onRequestDeviceAdmin()
                            } else {
                                onUpdateSetting("antiSettingsView", "Disable Prevent Uninstall") {
                                    it.copy(antiSettingsView = enable)
                                }
                            }
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    QuickFeatureSwitchRow(
                        title = "Block Newly Installed App",
                        icon = Icons.Filled.AppBlocking,
                        checked = uiState.settings.autoBlockNewApps,
                        tag = "home_toggle_block_new_app",
                        onCheckedChange = { enable ->
                            onUpdateSetting("autoBlockNewApps", "Disable Auto-Block New App") {
                                it.copy(autoBlockNewApps = enable)
                            }
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    QuickFeatureSwitchRow(
                        title = "Block Newly Installed Browser",
                        icon = Icons.Filled.PublicOff,
                        checked = uiState.settings.autoBlockNewBrowsers,
                        tag = "home_toggle_block_new_browser",
                        onCheckedChange = { enable ->
                            onUpdateSetting("autoBlockNewBrowsers", "Disable Auto-Block New Browser") {
                                it.copy(autoBlockNewBrowsers = enable)
                            }
                        }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    val partnerConfigured = uiState.settings.accountabilityPartnerName.isNotBlank()
                    QuickFeatureActionRow(
                        title = "Accountability Partner",
                        badgeText = if (partnerConfigured) uiState.settings.accountabilityPartnerName else "Set",
                        badgeActive = partnerConfigured,
                        icon = Icons.Filled.People,
                        tag = "home_accountability_partner",
                        onClick = { showPartnerDialog = true }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    QuickFeatureSwitchRow(
                        title = "Daily Affirmations",
                        icon = Icons.Filled.Favorite,
                        checked = uiState.settings.dailyAffirmationsEnabled,
                        tag = "home_toggle_daily_affirmations",
                        onCheckedChange = { enable ->
                            onUpdateSetting("dailyAffirmationsEnabled", "Toggle Daily Affirmations") {
                                it.copy(dailyAffirmationsEnabled = enable)
                            }
                            if (enable) expandAffirmationCard = true
                        },
                        onRowClick = { expandAffirmationCard = !expandAffirmationCard }
                    )

                    AnimatedVisibility(visible = uiState.settings.dailyAffirmationsEnabled || expandAffirmationCard) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "\"$currentAffirmation\"",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { affirmationOffset++ },
                                    modifier = Modifier.testTag("next_affirmation_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Refresh,
                                        contentDescription = "Next affirmation",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Button to Advanced Settings
        item {
            OutlinedButton(
                onClick = onOpenAdvancedSettings,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("open_advanced_settings_button"),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Icon(
                    imageVector = Icons.Filled.Tune,
                    contentDescription = "Advanced settings",
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Advanced Settings",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.weight(1f))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Go to Advanced Settings"
                )
            }
        }
    }

    if (showPartnerDialog) {
        var nameInput by remember { mutableStateOf(uiState.settings.accountabilityPartnerName) }
        var contactInput by remember { mutableStateOf(uiState.settings.accountabilityPartnerContact) }
        AlertDialog(
            onDismissRequest = { showPartnerDialog = false },
            title = { Text("Accountability Partner") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it },
                        label = { Text("Partner Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("partner_name_input")
                    )
                    OutlinedTextField(
                        value = contactInput,
                        onValueChange = { contactInput = it },
                        label = { Text("Phone or Email") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("partner_contact_input")
                    )
                    if (nameInput.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                val msg = "AmarGuard Check-In with ${nameInput.trim()}: Current Clean Streak is $streakFormatted (Best ${bestDays}d). Staying committed!"
                                val contact = contactInput.trim()
                                val intent = if (contact.contains("@")) {
                                    Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$contact")).apply {
                                        putExtra(Intent.EXTRA_SUBJECT, "AmarGuard Check-In")
                                        putExtra(Intent.EXTRA_TEXT, msg)
                                    }
                                } else {
                                    Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, msg)
                                    }
                                }
                                runCatching { context.startActivity(Intent.createChooser(intent, "Notify Partner")) }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .testTag("notify_partner_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Send,
                                contentDescription = "Send check-in",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Send Streak Check-In")
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveAccountabilityPartner(nameInput, contactInput)
                        showPartnerDialog = false
                    },
                    modifier = Modifier.testTag("save_partner_button")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPartnerDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showResetStreakDialog) {
        AlertDialog(
            onDismissRequest = { showResetStreakDialog = false },
            title = { Text("Reset Clean Streak?") },
            text = { Text("Your best streak (${bestDays}d) is kept safe.") },
            confirmButton = {
                Button(
                    onClick = {
                        showResetStreakDialog = false
                        onResetStreak()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_reset_streak")
                ) {
                    Text("Reset")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetStreakDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun QuickFeatureSwitchRow(
    title: String,
    icon: ImageVector,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit,
    onRowClick: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable { onRowClick?.invoke() ?: onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun QuickFeatureActionRow(
    title: String,
    badgeText: String,
    badgeActive: Boolean,
    icon: ImageVector,
    tag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = title,
            tint = if (badgeActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f)
        )
        StatusPill(label = badgeText, active = badgeActive)
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = title,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
