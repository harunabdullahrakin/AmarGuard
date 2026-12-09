package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.BlockedWebRuleEntity
import com.example.data.DnsFilterProfile
import com.example.data.GuardSettingsState
import com.example.data.PendingChangeEntity
import com.example.data.WebRuleType
import com.example.ui.GuardUiState

@Composable
fun BlocklistScreen(
    uiState: GuardUiState,
    onLockApp: (packageName: String, appName: String, durationMs: Long, strict: Boolean, persist: Boolean, cooldownMinutes: Int) -> Unit,
    onUnlockApp: (packageName: String, appName: String) -> Unit,
    onUpdateSetting: (settingKey: String, label: String, transform: (GuardSettingsState) -> GuardSettingsState) -> Unit,
    onToggleVpn: (Boolean) -> Unit,
    onSelectDnsProfile: (DnsFilterProfile) -> Unit,
    onToggleVisualShield: (Boolean) -> Unit,
    onAddWebRule: (String, WebRuleType) -> Unit,
    onToggleWebRule: (BlockedWebRuleEntity) -> Unit,
    onDeleteWebRule: (BlockedWebRuleEntity) -> Unit,
    onConfirmPendingChange: (PendingChangeEntity) -> Unit,
    onCancelPendingChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedSection by rememberSaveable { mutableIntStateOf(0) }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedSection == 0,
                    onClick = { selectedSection = 0 },
                    shape = RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    icon = { Icon(imageVector = Icons.Filled.Apps, contentDescription = "Blocked apps") },
                    label = { Text("Apps (${uiState.activeLockedAppCount})") },
                    modifier = Modifier.testTag("blocklist_tab_apps")
                )
                SegmentedButton(
                    selected = selectedSection == 1,
                    onClick = { selectedSection = 1 },
                    shape = RoundedCornerShape(topEnd = 14.dp, bottomEnd = 14.dp),
                    colors = SegmentedButtonDefaults.colors(
                        activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        activeContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    icon = { Icon(imageVector = Icons.Filled.FilterAlt, contentDescription = "Shorts and web") },
                    label = { Text("Shorts & Web") },
                    modifier = Modifier.testTag("blocklist_tab_filters")
                )
            }
        }

        if (selectedSection == 0) {
            AppLockerScreen(
                uiState = uiState,
                onLockApp = onLockApp,
                onUnlockApp = onUnlockApp,
                onConfirmPendingChange = onConfirmPendingChange,
                onCancelPendingChange = onCancelPendingChange,
                modifier = Modifier.weight(1f)
            )
        } else {
            FiltersScreen(
                uiState = uiState,
                onUpdateSetting = onUpdateSetting,
                onToggleVpn = onToggleVpn,
                onSelectDnsProfile = onSelectDnsProfile,
                onToggleVisualShield = onToggleVisualShield,
                onAddWebRule = onAddWebRule,
                onToggleWebRule = onToggleWebRule,
                onDeleteWebRule = onDeleteWebRule,
                onConfirmPendingChange = onConfirmPendingChange,
                onCancelPendingChange = onCancelPendingChange,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
