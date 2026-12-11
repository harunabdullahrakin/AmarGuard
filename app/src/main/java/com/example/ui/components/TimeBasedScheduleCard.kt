package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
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
import com.example.data.GuardDecisionEngine
import com.example.data.GuardSettingsState
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.TimeZone

private val COMMON_TIMEZONES = listOf(
    "Asia/Dhaka",
    "Asia/Kolkata",
    "Asia/Karachi",
    "Asia/Dubai",
    "Asia/Riyadh",
    "Asia/Singapore",
    "Asia/Tokyo",
    "Asia/Jakarta",
    "Europe/London",
    "Europe/Berlin",
    "Europe/Istanbul",
    "America/New_York",
    "America/Chicago",
    "America/Denver",
    "America/Los_Angeles",
    "America/Toronto",
    "Australia/Sydney",
    "Pacific/Auckland",
    "UTC"
)

private val DAY_LABELS = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TimeBasedScheduleCard(
    settings: GuardSettingsState,
    nowMs: Long,
    onUpdateSchedule: (
        settingKey: String,
        label: String,
        transform: (GuardSettingsState) -> GuardSettingsState
    ) -> Unit,
    modifier: Modifier = Modifier
) {
    var pickingStart by remember { mutableStateOf(false) }
    var pickingEnd by remember { mutableStateOf(false) }
    var showTimezoneDialog by remember { mutableStateOf(false) }

    val deviceTzId = remember { TimeZone.getDefault().id }
    val activeTz = remember(settings.scheduleTimeZoneId) {
        GuardDecisionEngine.resolveScheduleTimeZone(settings.scheduleTimeZoneId)
    }
    val scheduleActiveNow = GuardDecisionEngine.isWithinFocusScheduleAt(settings, nowMs)
    val tzSummary = GuardDecisionEngine.formatTimeZoneSummary(activeTz.id, nowMs)
    val startText = GuardDecisionEngine.formatMinuteOfDay(settings.scheduleStartMinutes)
    val endText = GuardDecisionEngine.formatMinuteOfDay(settings.scheduleEndMinutes)
    val isOvernight = settings.scheduleStartMinutes > settings.scheduleEndMinutes

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("time_based_schedule_card"),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (settings.scheduleEnabled && scheduleActiveNow) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            }
        )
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
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Schedule,
                        contentDescription = "Time-based block schedule",
                        tint = if (settings.scheduleEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Time-Based Block",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "$startText – $endText" +
                                (if (isOvernight) " (+1d)" else "") +
                                " • ${GuardDecisionEngine.formatDaysMask(settings.scheduleDaysMask)}",
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                            color = if (settings.scheduleEnabled && scheduleActiveNow) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
                Switch(
                    checked = settings.scheduleEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateSchedule(
                            "scheduleEnabled",
                            if (enabled) "Enable Time-Based Block" else "Disable Time-Based Block"
                        ) { cur ->
                            cur.copy(
                                scheduleEnabled = enabled,
                                scheduleTimeZoneId = cur.scheduleTimeZoneId.ifBlank { deviceTzId }
                            )
                        }
                    },
                    modifier = Modifier.testTag("toggle_focus_schedule")
                )
            }

            // Live status + detected timezone bar
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Public,
                            contentDescription = "User timezone",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = tzSummary,
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    StatusPill(
                        label = when {
                            !settings.scheduleEnabled -> "OFF"
                            scheduleActiveNow -> "BLOCKING NOW"
                            settings.scheduleBlockOnlyDuringWindow -> "PAUSED"
                            else -> "24/7 ACTIVE"
                        },
                        active = settings.scheduleEnabled && scheduleActiveNow,
                        isWarning = settings.scheduleEnabled && !scheduleActiveNow && settings.scheduleBlockOnlyDuringWindow
                    )
                }
            }

            // Mode selector: Exact Time Only vs Always On
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = settings.scheduleBlockOnlyDuringWindow,
                    onClick = {
                        onUpdateSchedule("scheduleModeOnly", "Block exact time only") { cur ->
                            cur.copy(
                                scheduleEnabled = true,
                                scheduleBlockOnlyDuringWindow = true,
                                scheduleTimeZoneId = cur.scheduleTimeZoneId.ifBlank { deviceTzId }
                            )
                        }
                    },
                    label = { Text("Block exact time only") },
                    modifier = Modifier.testTag("schedule_mode_exact_only")
                )
                FilterChip(
                    selected = !settings.scheduleBlockOnlyDuringWindow,
                    onClick = {
                        onUpdateSchedule("scheduleModeAlways", "Keep 24/7 shield + schedule") { cur ->
                            cur.copy(
                                scheduleEnabled = true,
                                scheduleBlockOnlyDuringWindow = false,
                                scheduleTimeZoneId = cur.scheduleTimeZoneId.ifBlank { deviceTzId }
                            )
                        }
                    },
                    label = { Text("Always block (24/7)") },
                    modifier = Modifier.testTag("schedule_mode_always")
                )
            }

            Text(
                text = if (settings.scheduleBlockOnlyDuringWindow) {
                    "Blocks apps, Shorts/Reels, websites, and explicit content ONLY during this exact window in your timezone. Outside this window, routine blocks pause automatically."
                } else {
                    "Keeps 24/7 protection active while enforcing extra strict focus during the scheduled window."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Exact Start & End Time Pickers
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .clickable { pickingStart = true }
                        .testTag("schedule_pick_start_button")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "START TIME",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = startText,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .clickable { pickingEnd = true }
                        .testTag("schedule_pick_end_button")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = "END TIME",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = endText,
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontFamily = JetBrainsMonoFamily,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Quick presets
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = settings.scheduleStartMinutes == 9 * 60 && settings.scheduleEndMinutes == 17 * 60,
                    onClick = {
                        onUpdateSchedule("schedulePreset", "Update Focus Schedule") { cur ->
                            cur.copy(
                                scheduleEnabled = true,
                                scheduleStartMinutes = 9 * 60,
                                scheduleEndMinutes = 17 * 60,
                                scheduleTimeZoneId = cur.scheduleTimeZoneId.ifBlank { deviceTzId }
                            )
                        }
                    },
                    label = { Text("09:00–17:00") },
                    modifier = Modifier.testTag("schedule_preset_work")
                )
                FilterChip(
                    selected = settings.scheduleStartMinutes == 22 * 60 && settings.scheduleEndMinutes == 7 * 60,
                    onClick = {
                        onUpdateSchedule("schedulePreset", "Update Focus Schedule") { cur ->
                            cur.copy(
                                scheduleEnabled = true,
                                scheduleStartMinutes = 22 * 60,
                                scheduleEndMinutes = 7 * 60,
                                scheduleTimeZoneId = cur.scheduleTimeZoneId.ifBlank { deviceTzId }
                            )
                        }
                    },
                    label = { Text("22:00–07:00") },
                    modifier = Modifier.testTag("schedule_preset_sleep")
                )
                FilterChip(
                    selected = settings.scheduleStartMinutes == 14 * 60 && settings.scheduleEndMinutes == 18 * 60,
                    onClick = {
                        onUpdateSchedule("schedulePreset", "Update Focus Schedule") { cur ->
                            cur.copy(
                                scheduleEnabled = true,
                                scheduleStartMinutes = 14 * 60,
                                scheduleEndMinutes = 18 * 60,
                                scheduleTimeZoneId = cur.scheduleTimeZoneId.ifBlank { deviceTzId }
                            )
                        }
                    },
                    label = { Text("14:00–18:00") },
                    modifier = Modifier.testTag("schedule_preset_afternoon")
                )
            }

            // Active Days of Week
            Text(text = "Active Days", style = MaterialTheme.typography.labelLarge)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DAY_LABELS.forEachIndexed { idx, dayName ->
                    val bit = 1 shl idx
                    val selected = (settings.scheduleDaysMask and bit) != 0
                    FilterChip(
                        selected = selected,
                        onClick = {
                            val toggled = if (selected) {
                                val next = settings.scheduleDaysMask and bit.inv()
                                if (next == 0) settings.scheduleDaysMask else next
                            } else {
                                settings.scheduleDaysMask or bit
                            }
                            if (toggled != settings.scheduleDaysMask) {
                                onUpdateSchedule("scheduleDays:$toggled", "Update active days") { cur ->
                                    cur.copy(
                                        scheduleDaysMask = toggled.coerceIn(1, 127),
                                        scheduleTimeZoneId = cur.scheduleTimeZoneId.ifBlank { deviceTzId }
                                    )
                                }
                            }
                        },
                        label = { Text(dayName) },
                        modifier = Modifier.testTag("schedule_day_$idx")
                    )
                }
            }

            // Timezone actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onUpdateSchedule("scheduleTzAuto", "Sync device timezone") { cur ->
                            cur.copy(scheduleTimeZoneId = deviceTzId)
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("schedule_use_device_tz_button")
                ) {
                    Text("Use Device TZ")
                }
                OutlinedButton(
                    onClick = { showTimezoneDialog = true },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("schedule_change_tz_button")
                ) {
                    Text("Change TZ")
                }
            }
        }
    }

    if (pickingStart) {
        val state = rememberTimePickerState(
            initialHour = (settings.scheduleStartMinutes / 60).coerceIn(0, 23),
            initialMinute = (settings.scheduleStartMinutes % 60).coerceIn(0, 59),
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { pickingStart = false },
            title = { Text("Select Exact Start Time") },
            text = { TimePicker(state = state) },
            confirmButton = {
                Button(
                    onClick = {
                        val nextStart = state.hour * 60 + state.minute
                        pickingStart = false
                        onUpdateSchedule("scheduleStart:$nextStart", "Update start time") { cur ->
                            cur.copy(
                                scheduleEnabled = true,
                                scheduleStartMinutes = nextStart,
                                scheduleTimeZoneId = cur.scheduleTimeZoneId.ifBlank { deviceTzId }
                            )
                        }
                    },
                    modifier = Modifier.testTag("schedule_start_confirm_button")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { pickingStart = false }) { Text("Cancel") }
            }
        )
    }

    if (pickingEnd) {
        val state = rememberTimePickerState(
            initialHour = (settings.scheduleEndMinutes / 60).coerceIn(0, 23),
            initialMinute = (settings.scheduleEndMinutes % 60).coerceIn(0, 59),
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { pickingEnd = false },
            title = { Text("Select Exact End Time") },
            text = { TimePicker(state = state) },
            confirmButton = {
                Button(
                    onClick = {
                        val nextEnd = state.hour * 60 + state.minute
                        pickingEnd = false
                        onUpdateSchedule("scheduleEnd:$nextEnd", "Update end time") { cur ->
                            cur.copy(
                                scheduleEnabled = true,
                                scheduleEndMinutes = nextEnd,
                                scheduleTimeZoneId = cur.scheduleTimeZoneId.ifBlank { deviceTzId }
                            )
                        }
                    },
                    modifier = Modifier.testTag("schedule_end_confirm_button")
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { pickingEnd = false }) { Text("Cancel") }
            }
        )
    }

    if (showTimezoneDialog) {
        var query by remember { mutableStateOf("") }
        val allZones = remember(deviceTzId) {
            val combined = LinkedHashSet<String>()
            combined.add(deviceTzId)
            combined.addAll(COMMON_TIMEZONES)
            combined.addAll(TimeZone.getAvailableIDs().filter { it.contains("/") }.sorted())
            combined.toList()
        }
        val filteredZones = remember(query, allZones) {
            val q = query.trim().lowercase()
            if (q.isEmpty()) allZones.take(30)
            else allZones.filter { it.lowercase().contains(q) }.take(50)
        }
        AlertDialog(
            onDismissRequest = { showTimezoneDialog = false },
            title = { Text("Select Your Timezone") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        label = { Text("Search city or region (e.g. Dhaka, New_York)") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("schedule_tz_search_input")
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                    ) {
                        items(filteredZones) { tzId ->
                            val isSelected = tzId == activeTz.id
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showTimezoneDialog = false
                                        onUpdateSchedule("scheduleTz:$tzId", "Change schedule timezone") { cur ->
                                            cur.copy(scheduleTimeZoneId = tzId)
                                        }
                                    }
                                    .padding(vertical = 10.dp, horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = tzId,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                                if (tzId == deviceTzId) {
                                    Text(
                                        text = "DEVICE",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTimezoneDialog = false }) { Text("Close") }
            }
        )
    }
}
