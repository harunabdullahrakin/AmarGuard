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
import com.example.data.GuardSettingsState
import com.example.data.WebRuleType
import com.example.ui.GuardUiState
import com.example.ui.components.ShieldToggleCard
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFamily

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FiltersScreen(
    uiState: GuardUiState,
    onUpdateSettings: ((GuardSettingsState) -> GuardSettingsState) -> Unit,
    onToggleVpn: (Boolean) -> Unit,
    onAddWebRule: (String, WebRuleType) -> Unit,
    onToggleWebRule: (BlockedWebRuleEntity) -> Unit,
    onDeleteWebRule: (BlockedWebRuleEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var ruleInput by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(WebRuleType.DOMAIN) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "Short-Form Video Blockers",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        }

        item {
            ShieldToggleCard(
                title = "Block YouTube Shorts",
                description = "Auto-closes Shorts player inside YouTube while keeping regular videos usable",
                icon = Icons.Filled.PlayCircle,
                checked = uiState.settings.blockYoutubeShorts,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_youtube_shorts",
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(blockYoutubeShorts = enabled) }
                }
            )
        }

        item {
            ShieldToggleCard(
                title = "Block Facebook Reels",
                description = "Detects and exits Facebook Reels feed automatically",
                icon = Icons.Filled.VideoLibrary,
                checked = uiState.settings.blockFacebookReels,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_facebook_reels",
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(blockFacebookReels = enabled) }
                }
            )
        }

        item {
            ShieldToggleCard(
                title = "Block Instagram Reels",
                description = "Auto-exits Reels viewer inside Instagram",
                icon = Icons.Filled.VideoLibrary,
                checked = uiState.settings.blockInstagramReels,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_instagram_reels",
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(blockInstagramReels = enabled) }
                }
            )
        }

        item {
            ShieldToggleCard(
                title = "Block TikTok",
                description = "Instant full app & web block for TikTok packages",
                icon = Icons.Filled.PublicOff,
                checked = uiState.settings.blockTiktok,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_tiktok",
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(blockTiktok = enabled) }
                }
            )
        }

        item {
            ShieldToggleCard(
                title = "Block Snapchat Spotlight",
                description = "Auto-closes Spotlight short-form video feed",
                icon = Icons.Filled.PlayCircle,
                checked = uiState.settings.blockSnapchatSpotlight,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_snapchat_spotlight",
                onCheckedChange = { enabled ->
                    onUpdateSettings { it.copy(blockSnapchatSpotlight = enabled) }
                }
            )
        }

        item {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Website & IP Address Shield",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(vertical = 4.dp)
            )
        }

        item {
            ShieldToggleCard(
                title = "Local DNS & IP VPN Blocker",
                description = "On-device VPN tunnel drops blocked domains & IPv4 routes with zero external servers",
                icon = Icons.Filled.VpnLock,
                checked = uiState.settings.vpnFilterEnabled,
                lockedByStrictMode = uiState.isMasterLocked,
                tag = "toggle_vpn_shield",
                onCheckedChange = onToggleVpn
            )
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Add Website, IP, or URL Keyword",
                        style = MaterialTheme.typography.titleMedium
                    )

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
                            label = { Text("IPv4 Address") },
                            modifier = Modifier.testTag("web_type_ip")
                        )
                        FilterChip(
                            selected = selectedType == WebRuleType.KEYWORD,
                            onClick = { selectedType = WebRuleType.KEYWORD },
                            label = { Text("URL Keyword") },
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
                                        WebRuleType.DOMAIN -> "e.g. reddit.com"
                                        WebRuleType.IP_ADDRESS -> "e.g. 198.51.100.4"
                                        WebRuleType.KEYWORD -> "e.g. youtube.com/shorts"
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
                                onAddWebRule(ruleInput, selectedType)
                                ruleInput = ""
                            },
                            modifier = Modifier
                                .height(54.dp)
                                .testTag("add_web_rule_button"),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = "Add block rule"
                            )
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
