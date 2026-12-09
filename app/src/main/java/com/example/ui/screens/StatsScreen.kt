package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DonutLarge
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AppUsageStat
import com.example.data.DayUsageSummary
import com.example.data.GuardDecisionEngine
import com.example.data.GuardEventType
import com.example.data.RecommendationAction
import com.example.data.UsageAnalyticsHelper
import com.example.ui.GuardUiState
import com.example.ui.components.AppPackageIcon
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFamily
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class TrendMetric {
    SCREEN_TIME,
    BLOCKS
}

private data class BreakdownSlice(
    val label: String,
    val count: Int,
    val color: Color
)

@Composable
fun StatsScreen(
    uiState: GuardUiState,
    onRequestUsageAccess: () -> Unit,
    onApplyRecommendation: (RecommendationAction) -> Unit,
    onOpenCalm: () -> Unit,
    onOpenBlocklist: () -> Unit,
    modifier: Modifier = Modifier
) {
    val usageGranted = uiState.permissions.usageAccessGranted
    val minuteBucket = uiState.nowMs / 60_000L
    val bucketNowMs = minuteBucket * 60_000L
    val streakDays = remember(uiState.settings.streakStartMs, minuteBucket) {
        GuardDecisionEngine.computeStreakDays(uiState.settings.streakStartMs, bucketNowMs)
    }
    val streakFormatted = remember(uiState.settings.streakStartMs, minuteBucket) {
        GuardDecisionEngine.formatStreakDuration(uiState.settings.streakStartMs, bucketNowMs)
    }
    val bestDays = maxOf(uiState.settings.bestStreakDays, streakDays)

    val daySummaries = remember(uiState.dailyUsageSummaries, uiState.events, minuteBucket) {
        if (uiState.dailyUsageSummaries.isNotEmpty()) {
            uiState.dailyUsageSummaries
        } else {
            UsageAnalyticsHelper.buildDayBuckets(bucketNowMs, days = 14).map { b ->
                val dayBlocks = uiState.events.count { evt ->
                    evt.timestampMs in b.startMs until b.endMs &&
                        evt.eventType != GuardEventType.URGE_SHIELD_ACTIVATED &&
                        evt.eventType != GuardEventType.CALM_MODE_STARTED
                }
                DayUsageSummary(
                    dayKey = b.dayKey,
                    shortLabel = b.shortLabel,
                    fullLabel = b.fullLabel,
                    startMs = b.startMs,
                    endMs = b.endMs,
                    totalScreenTimeMs = 0L,
                    appUsages = emptyList(),
                    blockedCount = dayBlocks
                )
            }
        }
    }

    // null means "All Days"
    var selectedDayKey by rememberSaveable { mutableStateOf<Int?>(null) }
    val selectedDaySummary = remember(daySummaries, selectedDayKey) {
        selectedDayKey?.let { key -> daySummaries.firstOrNull { it.dayKey == key } }
    }

    val hasAnyScreenTime = remember(daySummaries) {
        daySummaries.any { it.totalScreenTimeMs > 0L }
    }
    var selectedMetric by remember(usageGranted, hasAnyScreenTime) {
        mutableStateOf(
            if (usageGranted && hasAnyScreenTime) TrendMetric.SCREEN_TIME else TrendMetric.BLOCKS
        )
    }

    LaunchedEffect(usageGranted) {
        if (usageGranted && hasAnyScreenTime) {
            selectedMetric = TrendMetric.SCREEN_TIME
        }
    }

    val filteredEvents = remember(uiState.events, selectedDaySummary) {
        if (selectedDaySummary == null) {
            uiState.events
        } else {
            uiState.events.filter {
                it.timestampMs in selectedDaySummary.startMs until selectedDaySummary.endMs
            }
        }
    }

    val aggregatedAppUsages = remember(daySummaries, selectedDaySummary) {
        if (selectedDaySummary != null) {
            selectedDaySummary.appUsages
        } else {
            val byPkg = HashMap<String, AppUsageStat>()
            daySummaries.forEach { day ->
                day.appUsages.forEach { app ->
                    val existing = byPkg[app.packageName]
                    byPkg[app.packageName] = if (existing == null) {
                        app
                    } else {
                        existing.copy(
                            usageMs = existing.usageMs + app.usageMs,
                            launchCount = existing.launchCount + app.launchCount
                        )
                    }
                }
            }
            byPkg.values.sortedByDescending { it.usageMs }
        }
    }

    val displayedScreenTimeMs = remember(daySummaries, selectedDaySummary) {
        selectedDaySummary?.totalScreenTimeMs ?: daySummaries.sumOf { it.totalScreenTimeMs }
    }

    val displayedBlocksCount = remember(uiState.settings.totalBlocksCount, daySummaries, selectedDaySummary) {
        selectedDaySummary?.blockedCount ?: maxOf(
            uiState.settings.totalBlocksCount,
            daySummaries.sumOf { it.blockedCount }
        )
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error
    val outlineColor = MaterialTheme.colorScheme.outline

    val breakdownSlices = remember(filteredEvents, primaryColor, secondaryColor, tertiaryColor, errorColor, outlineColor) {
        val appCount = filteredEvents.count { it.eventType == GuardEventType.APP_BLOCKED }
        val shortsCount = filteredEvents.count {
            it.eventType == GuardEventType.SHORTS_BLOCKED || it.eventType == GuardEventType.REELS_BLOCKED
        }
        val webCount = filteredEvents.count { it.eventType == GuardEventType.WEB_BLOCKED }
        val visualCount = filteredEvents.count { it.eventType == GuardEventType.VISUAL_CONTENT_DETECTED }
        val tamperCount = filteredEvents.count {
            it.eventType == GuardEventType.SETTINGS_TAMPER_BLOCKED || it.eventType == GuardEventType.POWER_MENU_BLOCKED
        }
        listOf(
            BreakdownSlice("App Locks", appCount, primaryColor),
            BreakdownSlice("Shorts & Reels", shortsCount, tertiaryColor),
            BreakdownSlice("Website & IP", webCount, secondaryColor),
            BreakdownSlice("Visual Shield", visualCount, errorColor),
            BreakdownSlice("Anti-Tamper", tamperCount, outlineColor)
        )
    }

    val topBlockedApps = remember(uiState.lockedApps, filteredEvents, selectedDaySummary) {
        if (selectedDaySummary == null) {
            uiState.lockedApps
                .filter { it.attemptCount > 0 }
                .sortedByDescending { it.attemptCount }
                .take(6)
                .map { Triple(it.packageName, it.appName, it.attemptCount) }
        } else {
            val lockedByPkg = uiState.lockedAppMap
            filteredEvents
                .filter {
                    it.packageName != null && (
                        it.eventType == GuardEventType.APP_BLOCKED ||
                            it.eventType == GuardEventType.SHORTS_BLOCKED ||
                            it.eventType == GuardEventType.REELS_BLOCKED
                        )
                }
                .groupingBy { it.packageName!! }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .take(6)
                .map { (pkg, cnt) ->
                    val name = lockedByPkg[pkg]?.appName
                        ?: pkg.substringAfterLast('.').replaceFirstChar(Char::uppercase)
                    Triple(pkg, name, cnt)
                }
        }
    }

    val recommendations = remember(
        usageGranted,
        aggregatedAppUsages,
        filteredEvents,
        uiState.lockedApps,
        uiState.settings,
        minuteBucket
    ) {
        UsageAnalyticsHelper.buildRecommendations(
            usageAccessGranted = usageGranted,
            appUsages = aggregatedAppUsages,
            events = filteredEvents,
            lockedApps = uiState.lockedAppMap,
            settings = uiState.settings,
            nowMs = bucketNowMs
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("my_stats_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Optional Usage Access Opt-in / Status
        item {
            if (!usageGranted) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f)
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.QueryStats,
                                contentDescription = "Usage Access",
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Allow Usage Access (Optional)",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "See screen time charts across all days, per-app usage, and personalized lock recommendations.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Button(
                            onClick = onRequestUsageAccess,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("stats_allow_usage_access_button")
                        ) {
                            Text("Allow Usage Access")
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "Usage Access Granted",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Usage Access Active • 14-day history ready",
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                        TextButton(
                            onClick = onRequestUsageAccess,
                            modifier = Modifier.testTag("stats_manage_usage_access_button")
                        ) {
                            Text("Settings")
                        }
                    }
                }
            }
        }

        // 2. Day Selector Strip ("All Days" + Today + Yesterday + previous days)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = selectedDaySummary?.fullLabel ?: "All Days (Last 14 Days)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (selectedDaySummary != null) {
                        TextButton(
                            onClick = { selectedDayKey = null },
                            modifier = Modifier.testTag("stats_show_all_days_link")
                        ) {
                            Text("Show All Days")
                        }
                    }
                }

                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("stats_day_selector_row")
                ) {
                    item {
                        FilterChip(
                            selected = selectedDayKey == null,
                            onClick = { selectedDayKey = null },
                            label = { Text("All Days") },
                            modifier = Modifier.testTag("stats_day_chip_all")
                        )
                    }
                    items(daySummaries.reversed(), key = { it.dayKey }) { day ->
                        FilterChip(
                            selected = selectedDayKey == day.dayKey,
                            onClick = {
                                selectedDayKey = if (selectedDayKey == day.dayKey) null else day.dayKey
                            },
                            label = { Text(day.shortLabel) },
                            modifier = Modifier.testTag("stats_day_chip_${day.dayKey}")
                        )
                    }
                }
            }
        }

        // 3. Streak Banner + 4-card KPI Summary
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.LocalFireDepartment,
                            contentDescription = "Streak",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(32.dp)
                        )
                        Column {
                            Text(
                                text = "Current Streak",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = streakFormatted,
                                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = JetBrainsMonoFamily),
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    StatusPill(label = "BEST ${bestDays}D", active = bestDays > 0)
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatGridCard(
                    title = if (selectedDaySummary == null) "Screen Time (14d)" else "Screen Time",
                    value = if (usageGranted) {
                        UsageAnalyticsHelper.formatDurationShort(displayedScreenTimeMs)
                    } else {
                        "No Access"
                    },
                    icon = Icons.Filled.Timer,
                    modifier = Modifier.weight(1f)
                )
                StatGridCard(
                    title = if (selectedDaySummary == null) "Total Blocked" else "Day Blocked",
                    value = displayedBlocksCount.toString(),
                    icon = Icons.Filled.Shield,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                StatGridCard(
                    title = "Calm Sessions",
                    value = "${uiState.settings.totalCalmSessions} (${uiState.settings.totalCalmMinutes}m)",
                    icon = Icons.Filled.SelfImprovement,
                    modifier = Modifier.weight(1f)
                )
                StatGridCard(
                    title = "Active Locks",
                    value = "${uiState.activeLockedAppCount} (${uiState.settings.totalLockdownsTriggered} locks)",
                    icon = Icons.Filled.Lock,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // 4. Interactive 14-Day Bar Chart (Screen Time or Blocks)
        item {
            DailyTrendChartCard(
                days = daySummaries,
                selectedDayKey = selectedDayKey,
                metric = selectedMetric,
                usageGranted = usageGranted,
                onSelectMetric = { selectedMetric = it },
                onSelectDay = { dayKey ->
                    selectedDayKey = if (selectedDayKey == dayKey) null else dayKey
                }
            )
        }

        // 5. Blocks by Shield Donut Chart + Progress Bars
        item {
            ShieldDonutBreakdownCard(
                slices = breakdownSlices,
                periodLabel = selectedDaySummary?.shortLabel ?: "All Days"
            )
        }

        // 6. Top Screen Time Apps (when Usage Access is granted)
        if (usageGranted) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (selectedDaySummary == null) {
                            "Most Used Apps (14d)"
                        } else {
                            "App Usage • ${selectedDaySummary.shortLabel}"
                        },
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    if (aggregatedAppUsages.isNotEmpty()) {
                        Text(
                            text = UsageAnalyticsHelper.formatDurationShort(displayedScreenTimeMs),
                            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (aggregatedAppUsages.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "No screen usage recorded for this period yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                val maxAppUsageMs = aggregatedAppUsages.maxOf { it.usageMs }.coerceAtLeast(1L)
                items(aggregatedAppUsages.take(8), key = { "usage_${it.packageName}" }) { appUsage ->
                    val existingLock = uiState.lockedAppMap[appUsage.packageName]
                    val isLocked = existingLock != null && GuardDecisionEngine.isAppActivelyLocked(existingLock, uiState.nowMs)
                    val ratio = (appUsage.usageMs.toFloat() / maxAppUsageMs.toFloat()).coerceIn(0.04f, 1f)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AppPackageIcon(
                                    packageName = appUsage.packageName,
                                    appName = appUsage.appName,
                                    highlighted = isLocked,
                                    size = 38.dp
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = appUsage.appName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            append(UsageAnalyticsHelper.formatDurationShort(appUsage.usageMs))
                                            if (appUsage.launchCount > 0) {
                                                append(" • ${appUsage.launchCount} opens")
                                            }
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (isLocked) {
                                    StatusPill(label = "LOCKED", active = true)
                                } else {
                                    FilledTonalButton(
                                        onClick = {
                                            onApplyRecommendation(
                                                RecommendationAction.LockApp(
                                                    packageName = appUsage.packageName,
                                                    appName = appUsage.appName
                                                )
                                            )
                                        },
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.testTag("stats_lock_app_${appUsage.packageName}")
                                    ) {
                                        Text("Lock 24h", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(100.dp)),
                                color = if (isLocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                            )
                        }
                    }
                }
            }
        }

        // 7. Smart Recommendations
        if (recommendations.isNotEmpty()) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lightbulb,
                        contentDescription = "Recommendations",
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Recommendations",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            items(recommendations, key = { it.id }) { rec ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = rec.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = rec.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(
                            onClick = {
                                when (rec.action) {
                                    RecommendationAction.GrantUsageAccess -> onRequestUsageAccess()
                                    RecommendationAction.OpenCalm -> onOpenCalm()
                                    RecommendationAction.OpenBlocklist -> onOpenBlocklist()
                                    else -> onApplyRecommendation(rec.action)
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("stats_rec_${rec.id}")
                        ) {
                            Text(rec.actionLabel)
                        }
                    }
                }
            }
        }

        // 8. Most Blocked Apps
        if (topBlockedApps.isNotEmpty()) {
            item {
                Text(
                    text = if (selectedDaySummary == null) {
                        "Most Blocked Apps"
                    } else {
                        "Blocked on ${selectedDaySummary.shortLabel}"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            items(topBlockedApps, key = { "blocked_${it.first}" }) { (pkg, name, count) ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AppPackageIcon(
                            packageName = pkg,
                            appName = name,
                            highlighted = true,
                            size = 40.dp
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(label = "${count}x", active = true, isWarning = true)
                    }
                }
            }
        }

        // 9. Activity Log for Selected Day / All Days
        item {
            Text(
                text = if (selectedDaySummary == null) {
                    "Recent Shield Activity"
                } else {
                    "Shield Activity • ${selectedDaySummary.shortLabel}"
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        if (filteredEvents.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No blocked attempts recorded in this period.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(filteredEvents.take(15), key = { it.id }) { event ->
                val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = event.title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (event.detail.isNotBlank()) {
                                Text(
                                    text = event.detail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = fmt.format(Date(event.timestampMs)),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DailyTrendChartCard(
    days: List<DayUsageSummary>,
    selectedDayKey: Int?,
    metric: TrendMetric,
    usageGranted: Boolean,
    onSelectMetric: (TrendMetric) -> Unit,
    onSelectDay: (Int) -> Unit
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val mutedColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.34f)
    val trackGuideColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)

    val values = remember(days, metric) {
        days.map { day ->
            when (metric) {
                TrendMetric.SCREEN_TIME -> (day.totalScreenTimeMs / 60_000L).toFloat()
                TrendMetric.BLOCKS -> day.blockedCount.toFloat()
            }
        }
    }
    val maxVal = (values.maxOrNull() ?: 0f).coerceAtLeast(1f)
    val peakLabel = when (metric) {
        TrendMetric.SCREEN_TIME -> UsageAnalyticsHelper.formatDurationShort(
            (days.maxOfOrNull { it.totalScreenTimeMs } ?: 0L)
        )
        TrendMetric.BLOCKS -> "${days.maxOfOrNull { it.blockedCount } ?: 0} peak"
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("stats_daily_chart_card"),
        shape = RoundedCornerShape(20.dp),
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Analytics,
                        contentDescription = "Daily Chart",
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(
                            text = "14-Day Activity Graph",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Tap any bar to filter day • Peak $peakLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = metric == TrendMetric.SCREEN_TIME,
                    onClick = { onSelectMetric(TrendMetric.SCREEN_TIME) },
                    enabled = usageGranted,
                    label = { Text("Screen Time") },
                    modifier = Modifier.testTag("stats_chart_metric_usage")
                )
                FilterChip(
                    selected = metric == TrendMetric.BLOCKS,
                    onClick = { onSelectMetric(TrendMetric.BLOCKS) },
                    label = { Text("Blocks") },
                    modifier = Modifier.testTag("stats_chart_metric_blocks")
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(144.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val count = days.size.coerceAtLeast(1)
                    val slotW = size.width / count
                    val barW = (slotW * 0.56f).coerceAtMost(28.dp.toPx())
                    val topPad = 8.dp.toPx()
                    val chartH = (size.height - topPad - 4.dp.toPx()).coerceAtLeast(24f)

                    // Subtle baseline & midpoint guides
                    drawLine(
                        color = trackGuideColor,
                        start = Offset(0f, topPad + chartH * 0.5f),
                        end = Offset(size.width, topPad + chartH * 0.5f),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawLine(
                        color = trackGuideColor,
                        start = Offset(0f, topPad + chartH),
                        end = Offset(size.width, topPad + chartH),
                        strokeWidth = 1.dp.toPx()
                    )

                    days.forEachIndexed { idx, day ->
                        val v = values[idx]
                        val ratio = if (v <= 0f) 0.04f else (v / maxVal).coerceIn(0.08f, 1f)
                        val barH = chartH * ratio
                        val left = idx * slotW + (slotW - barW) / 2f
                        val top = topPad + (chartH - barH)
                        val isHighlighted = selectedDayKey == null || selectedDayKey == day.dayKey
                        val barColor = if (selectedDayKey == day.dayKey) {
                            activeColor
                        } else if (isHighlighted) {
                            if (v > 0f) activeColor.copy(alpha = 0.8f) else mutedColor
                        } else {
                            mutedColor
                        }
                        drawRoundRect(
                            color = barColor,
                            topLeft = Offset(left, top),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                        )
                    }
                }

                // Tappable column hit areas aligned over bars
                Row(modifier = Modifier.fillMaxSize()) {
                    days.forEach { day ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable { onSelectDay(day.dayKey) }
                        )
                    }
                }
            }

            // Day axis labels row (show alternating or short initial + Today)
            Row(modifier = Modifier.fillMaxWidth()) {
                days.forEachIndexed { idx, day ->
                    val showLabel = idx == days.lastIndex || idx == 0 || idx % 3 == 0 || selectedDayKey == day.dayKey
                    val lbl = if (!showLabel) {
                        ""
                    } else if (day.shortLabel == "Today") {
                        "Today"
                    } else {
                        day.shortLabel.take(3)
                    }
                    Text(
                        text = lbl,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = if (selectedDayKey == day.dayKey) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontWeight = if (selectedDayKey == day.dayKey) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ShieldDonutBreakdownCard(
    slices: List<BreakdownSlice>,
    periodLabel: String
) {
    val totalCount = slices.sumOf { it.count }
    val maxCount = (slices.maxOfOrNull { it.count } ?: 1).coerceAtLeast(1)
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.DonutLarge,
                        contentDescription = "Block breakdown",
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Blocks by Shield • $periodLabel",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier.size(110.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokeWidth = 16.dp.toPx()
                        val inset = strokeWidth / 2f
                        val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                        if (totalCount == 0) {
                            drawArc(
                                color = trackColor,
                                startAngle = -90f,
                                sweepAngle = 360f,
                                useCenter = false,
                                topLeft = Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                            )
                        } else {
                            var startAngle = -90f
                            slices.filter { it.count > 0 }.forEach { slice ->
                                val sweep = (slice.count.toFloat() / totalCount.toFloat()) * 360f
                                drawArc(
                                    color = slice.color,
                                    startAngle = startAngle,
                                    sweepAngle = (sweep - 3f).coerceAtLeast(4f),
                                    useCenter = false,
                                    topLeft = Offset(inset, inset),
                                    size = arcSize,
                                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                                )
                                startAngle += sweep
                            }
                        }
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = totalCount.toString(),
                            style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFamily),
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "blocks",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    slices.forEach { slice ->
                        val ratio = (slice.count.toFloat() / maxCount.toFloat()).coerceIn(0f, 1f)
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(slice.color)
                                    )
                                    Text(
                                        text = slice.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = slice.count.toString(),
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            LinearProgressIndicator(
                                progress = { ratio },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(100.dp)),
                                color = slice.color,
                                trackColor = trackColor
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatGridCard(
    title: String,
    value: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFamily),
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
