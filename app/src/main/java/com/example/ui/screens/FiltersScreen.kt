package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.PublicOff
import androidx.compose.material.icons.filled.RemoveRedEye
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.VpnLock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import com.example.data.BlockedWebRuleEntity
import com.example.data.DnsFilterProfile
import com.example.data.GuardSettingsState
import com.example.data.PendingChangeEntity
import com.example.data.VisualSensitivity
import com.example.data.VisualShieldActionMode
import com.example.data.WebRuleType
import com.example.ui.GuardUiState
import com.example.ui.components.PendingChangesCard
import com.example.ui.components.ShieldToggleCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFamily

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FiltersScreen(
    uiState: GuardUiState,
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
    var ruleInput by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(WebRuleType.DOMAIN) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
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

        // Optional Always-On Visual Nudity & Semi-Nude Screen Shield
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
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
                                imageVector = Icons.Filled.RemoveRedEye,
                                contentDescription = "Visual screen shield",
                                tint = if (uiState.isVisualCaptureRunning) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "Visual Screen Shield",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                StatusPill(
                                    label = when {
                                        uiState.isVisualCaptureRunning -> "ALWAYS-ON SCANNING"
                                        uiState.settings.visualShieldEnabled -> "PAUSED • TAP TO RESUME"
                                        else -> "OPTIONAL"
                                    },
                                    active = uiState.isVisualCaptureRunning,
                                    isWarning = uiState.settings.visualShieldEnabled && !uiState.isVisualCaptureRunning
                                )
                            }
                        }
                        Switch(
                            checked = uiState.isVisualCaptureRunning,
                            onCheckedChange = onToggleVisualShield,
                            modifier = Modifier.testTag("toggle_visual_shield")
                        )
                    }

                    Text("Action", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = uiState.settings.visualShieldMode == VisualShieldActionMode.BLUR_ONLY,
                            onClick = {
                                onUpdateSetting("visualShieldMode:${VisualShieldActionMode.BLUR_ONLY.name}", "Set Visual Mode: Blur") {
                                    it.copy(visualShieldMode = VisualShieldActionMode.BLUR_ONLY)
                                }
                            },
                            label = { Text("Blur Only") },
                            modifier = Modifier.testTag("visual_mode_blur")
                        )
                        FilterChip(
                            selected = uiState.settings.visualShieldMode == VisualShieldActionMode.BLUR_AND_BLOCK,
                            onClick = {
                                onUpdateSetting("visualShieldMode:${VisualShieldActionMode.BLUR_AND_BLOCK.name}", "Set Visual Mode: Blur + Block") {
                                    it.copy(visualShieldMode = VisualShieldActionMode.BLUR_AND_BLOCK)
                                }
                            },
                            label = { Text("Blur + Block") },
                            modifier = Modifier.testTag("visual_mode_blur_block")
                        )
                        FilterChip(
                            selected = uiState.settings.visualShieldMode == VisualShieldActionMode.BLOCK_ALL,
                            onClick = {
                                onUpdateSetting("visualShieldMode:${VisualShieldActionMode.BLOCK_ALL.name}", "Set Visual Mode: Block All") {
                                    it.copy(visualShieldMode = VisualShieldActionMode.BLOCK_ALL)
                                }
                            },
                            label = { Text("Block All") },
                            modifier = Modifier.testTag("visual_mode_block_all")
                        )
                    }

                    Text("Sensitivity", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VisualSensitivity.entries.forEach { level ->
                            FilterChip(
                                selected = uiState.settings.visualSensitivity == level,
                                onClick = {
                                    onUpdateSetting("visualSensitivity:${level.name}", "Set Visual Sensitivity: ${level.name}") {
                                        it.copy(visualSensitivity = level)
                                    }
                                },
                                label = { Text(level.name.lowercase().replaceFirstChar(Char::uppercase)) },
                                modifier = Modifier.testTag("visual_sens_${level.name.lowercase()}")
                            )
                        }
                        FilterChip(
                            selected = uiState.settings.visualScanIntervalMs == 1000L,
                            onClick = {
                                onUpdateSetting("visualScanIntervalMs:1000", "Set Scan Interval: 1s") {
                                    it.copy(visualScanIntervalMs = 1000L)
                                }
                            },
                            label = { Text("1s Scan") },
                            modifier = Modifier.testTag("visual_interval_1s")
                        )
                        FilterChip(
                            selected = uiState.settings.visualScanIntervalMs == 2000L,
                            onClick = {
                                onUpdateSetting("visualScanIntervalMs:2000", "Set Scan Interval: 2s Saver") {
                                    it.copy(visualScanIntervalMs = 2000L)
                                }
                            },
                            label = { Text("2s Saver") },
                            modifier = Modifier.testTag("visual_interval_2s")
                        )
                    }
                }
            }
        }

        item {
            ShieldToggleCard(
                title = "Nude Content Block",
                icon = Icons.Filled.PublicOff,
                checked = uiState.settings.blockNudeContent,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_block_nude",
                onCheckedChange = { enabled ->
                    onUpdateSetting("blockNudeContent", "Disable Nude Content Block") {
                        it.copy(blockNudeContent = enabled)
                    }
                }
            )
        }

        item {
            ShieldToggleCard(
                title = "Semi-Nude Content Block",
                icon = Icons.Filled.RemoveRedEye,
                checked = uiState.settings.blockSemiNudeContent,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_block_semi_nude",
                onCheckedChange = { enabled ->
                    onUpdateSetting("blockSemiNudeContent", "Disable Semi-Nude Content Block") {
                        it.copy(blockSemiNudeContent = enabled)
                    }
                }
            )
        }

        item {
            Text(
                text = "Short-Form Blockers",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(vertical = 2.dp)
            )
        }

        item {
            ShieldToggleCard(
                title = "YouTube Shorts",
                icon = Icons.Filled.PlayCircle,
                checked = uiState.settings.blockYoutubeShorts,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_youtube_shorts",
                onCheckedChange = { enabled ->
                    onUpdateSetting("blockYoutubeShorts", "Disable YouTube Shorts Blocker") {
                        it.copy(blockYoutubeShorts = enabled)
                    }
                }
            )
        }

        item {
            ShieldToggleCard(
                title = "Facebook Reels",
                icon = Icons.Filled.VideoLibrary,
                checked = uiState.settings.blockFacebookReels,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_facebook_reels",
                onCheckedChange = { enabled ->
                    onUpdateSetting("blockFacebookReels", "Disable Facebook Reels Blocker") {
                        it.copy(blockFacebookReels = enabled)
                    }
                }
            )
        }

        item {
            ShieldToggleCard(
                title = "Instagram Reels",
                icon = Icons.Filled.VideoLibrary,
                checked = uiState.settings.blockInstagramReels,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_instagram_reels",
                onCheckedChange = { enabled ->
                    onUpdateSetting("blockInstagramReels", "Disable Instagram Reels Blocker") {
                        it.copy(blockInstagramReels = enabled)
                    }
                }
            )
        }

        item {
            ShieldToggleCard(
                title = "TikTok",
                icon = Icons.Filled.PublicOff,
                checked = uiState.settings.blockTiktok,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_tiktok",
                onCheckedChange = { enabled ->
                    onUpdateSetting("blockTiktok", "Disable TikTok Blocker") {
                        it.copy(blockTiktok = enabled)
                    }
                }
            )
        }

        item {
            ShieldToggleCard(
                title = "Snapchat Spotlight",
                icon = Icons.Filled.PlayCircle,
                checked = uiState.settings.blockSnapchatSpotlight,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_snapchat_spotlight",
                onCheckedChange = { enabled ->
                    onUpdateSetting("blockSnapchatSpotlight", "Disable Snapchat Spotlight Blocker") {
                        it.copy(blockSnapchatSpotlight = enabled)
                    }
                }
            )
        }

        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Website & IP Shield",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(vertical = 2.dp)
            )
        }

        item {
            ShieldToggleCard(
                title = "DNS & IP VPN Blocker",
                icon = Icons.Filled.VpnLock,
                checked = uiState.settings.vpnFilterEnabled,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_vpn_shield",
                onCheckedChange = onToggleVpn
            )
        }

        item {
            val activeDns = uiState.settings.dnsFilterProfile
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "DNS Protection Provider",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        StatusPill(
                            label = if (activeDns == DnsFilterProfile.CLEANBROWSING_FAMILY) "DEFAULT" else activeDns.shortLabel,
                            active = activeDns != DnsFilterProfile.GOOGLE_STANDARD
                        )
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DnsFilterProfile.entries.forEach { profile ->
                            FilterChip(
                                selected = activeDns == profile,
                                onClick = { onSelectDnsProfile(profile) },
                                label = {
                                    Text(
                                        if (profile == DnsFilterProfile.CLEANBROWSING_FAMILY) {
                                            "CleanBrowsing Family"
                                        } else {
                                            profile.label
                                        }
                                    )
                                },
                                modifier = Modifier.testTag("dns_profile_${profile.name.lowercase()}")
                            )
                        }
                    }

                    Text(
                        text = activeDns.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Primary ${activeDns.primaryIp} • Fallback ${activeDns.fallbackIps.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = selectedType == WebRuleType.DOMAIN,
                            onClick = { selectedType = WebRuleType.DOMAIN },
                            label = { Text("Domain") },
                            modifier = Modifier.testTag("web_type_domain")
                        )
                        FilterChip(
                            selected = selectedType == WebRuleType.IP_ADDRESS,
                            onClick = { selectedType = WebRuleType.IP_ADDRESS },
                            label = { Text("IPv4") },
                            modifier = Modifier.testTag("web_type_ip")
                        )
                        FilterChip(
                            selected = selectedType == WebRuleType.KEYWORD,
                            onClick = { selectedType = WebRuleType.KEYWORD },
                            label = { Text("Keyword") },
                            modifier = Modifier.testTag("web_type_keyword")
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = ruleInput,
                            onValueChange = { ruleInput = it },
                            placeholder = {
                                Text(
                                    when (selectedType) {
                                        WebRuleType.DOMAIN -> "reddit.com"
                                        WebRuleType.IP_ADDRESS -> "198.51.100.4"
                                        WebRuleType.KEYWORD -> "youtube.com/shorts"
                                    }
                                )
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("web_rule_input")
                        )

                        Button(
                            onClick = {
                                val candidate = ruleInput.trim()
                                if (candidate.isNotEmpty()) {
                                    onAddWebRule(candidate, selectedType)
                                    ruleInput = ""
                                }
                            },
                            enabled = ruleInput.isNotBlank(),
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("add_web_rule_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(imageVector = Icons.Filled.Add, contentDescription = "Add block rule")
                        }
                    }
                }
            }
        }

        items(uiState.webRules, key = { it.id }) { rule ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Language,
                        contentDescription = rule.ruleType.name,
                        tint = if (rule.isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = rule.pattern,
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            StatusPill(label = rule.ruleType.name, active = rule.isEnabled)
                            StatusPill(label = rule.category, active = false)
                        }
                    }
                    Switch(
                        checked = rule.isEnabled,
                        onCheckedChange = { onToggleWebRule(rule) },
                        modifier = Modifier.testTag("toggle_web_rule_${rule.id}")
                    )
                    IconButton(
                        onClick = { onDeleteWebRule(rule) },
                        modifier = Modifier.testTag("delete_web_rule_${rule.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "Delete ${rule.pattern}",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}
