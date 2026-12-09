package com.example.data

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class DayBucket(
    val dayKey: Int,
    val shortLabel: String,
    val fullLabel: String,
    val startMs: Long,
    val endMs: Long
)

object UsageAnalyticsHelper {

    fun buildDayBuckets(nowMs: Long = System.currentTimeMillis(), days: Int = 14): List<DayBucket> {
        val shortFmt = SimpleDateFormat("EEE", Locale.getDefault())
        val fullFmt = SimpleDateFormat("EEE, MMM d", Locale.getDefault())
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val buckets = ArrayList<DayBucket>(days)
        for (offset in 0 until days) {
            val dayCal = (cal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, -offset)
            }
            val startMs = dayCal.timeInMillis
            val endMs = if (offset == 0) {
                nowMs + 1_000L
            } else {
                (dayCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }.timeInMillis
            }
            val key = GuardDecisionEngine.currentDayKey(startMs)
            val shortLabel = when (offset) {
                0 -> "Today"
                1 -> "Yest"
                else -> shortFmt.format(Date(startMs))
            }
            val fullLabel = when (offset) {
                0 -> "Today (${fullFmt.format(Date(startMs))})"
                1 -> "Yesterday (${fullFmt.format(Date(startMs))})"
                else -> fullFmt.format(Date(startMs))
            }
            buckets.add(
                DayBucket(
                    dayKey = key,
                    shortLabel = shortLabel,
                    fullLabel = fullLabel,
                    startMs = startMs,
                    endMs = endMs
                )
            )
        }
        // Oldest -> Newest for left-to-right chart rendering
        return buckets.reversed()
    }

    fun queryDailyUsageSummaries(
        context: Context,
        usageAccessGranted: Boolean,
        events: List<GuardEventEntity>,
        installedApps: List<InstalledAppInfo>,
        excludedPackages: Set<String>,
        nowMs: Long = System.currentTimeMillis(),
        days: Int = 14
    ): List<DayUsageSummary> {
        val buckets = buildDayBuckets(nowMs, days)
        val rangeStart = buckets.first().startMs
        val appNameByPkg = HashMap<String, String>()
        installedApps.forEach { appNameByPkg[it.packageName] = it.appName }

        // Map dayKey -> (pkg -> durationMs) and (pkg -> launchCount)
        val perDayDurations = HashMap<Int, MutableMap<String, Long>>()
        val perDayLaunches = HashMap<Int, MutableMap<String, Int>>()

        if (usageAccessGranted) {
            val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            if (usm != null) {
                collectFromUsageEvents(
                    usm = usm,
                    rangeStart = rangeStart,
                    nowMs = nowMs,
                    excludedPackages = excludedPackages,
                    perDayDurations = perDayDurations,
                    perDayLaunches = perDayLaunches
                )
                if (perDayDurations.isEmpty()) {
                    collectFallbackDailyStats(
                        usm = usm,
                        buckets = buckets,
                        excludedPackages = excludedPackages,
                        perDayDurations = perDayDurations
                    )
                }
            }
        }

        val pm = context.packageManager
        return buckets.map { bucket ->
            val pkgDurations = perDayDurations[bucket.dayKey].orEmpty()
            val pkgLaunches = perDayLaunches[bucket.dayKey].orEmpty()

            val appStats = pkgDurations.entries
                .filter { it.value >= 1_000L }
                .map { (pkg, ms) ->
                    val label = appNameByPkg[pkg] ?: resolvePackageLabel(pm, pkg).also {
                        appNameByPkg[pkg] = it
                    }
                    AppUsageStat(
                        packageName = pkg,
                        appName = label,
                        usageMs = ms,
                        launchCount = pkgLaunches[pkg] ?: 0
                    )
                }
                .sortedByDescending { it.usageMs }

            val dayBlockedCount = events.count { evt ->
                evt.timestampMs in bucket.startMs until bucket.endMs &&
                    evt.eventType != GuardEventType.URGE_SHIELD_ACTIVATED &&
                    evt.eventType != GuardEventType.CALM_MODE_STARTED
            }

            DayUsageSummary(
                dayKey = bucket.dayKey,
                shortLabel = bucket.shortLabel,
                fullLabel = bucket.fullLabel,
                startMs = bucket.startMs,
                endMs = bucket.endMs,
                totalScreenTimeMs = appStats.sumOf { it.usageMs },
                appUsages = appStats,
                blockedCount = dayBlockedCount
            )
        }
    }

    @Suppress("DEPRECATION")
    private fun collectFromUsageEvents(
        usm: UsageStatsManager,
        rangeStart: Long,
        nowMs: Long,
        excludedPackages: Set<String>,
        perDayDurations: MutableMap<Int, MutableMap<String, Long>>,
        perDayLaunches: MutableMap<Int, MutableMap<String, Int>>
    ) {
        val usageEvents = runCatching { usm.queryEvents(rangeStart, nowMs) }.getOrNull() ?: return
        val activeStartByPkg = HashMap<String, Long>()
        val event = UsageEvents.Event()

        while (usageEvents.hasNextEvent()) {
            usageEvents.getNextEvent(event)
            val pkg = event.packageName ?: continue
            if (pkg in excludedPackages || pkg in GuardDecisionEngine.SETTINGS_PACKAGES) continue

            val type = event.eventType
            val isResume = type == UsageEvents.Event.ACTIVITY_RESUMED ||
                type == UsageEvents.Event.MOVE_TO_FOREGROUND
            val isPause = type == UsageEvents.Event.ACTIVITY_PAUSED ||
                type == UsageEvents.Event.MOVE_TO_BACKGROUND ||
                type == UsageEvents.Event.ACTIVITY_STOPPED

            if (isResume) {
                activeStartByPkg[pkg] = event.timeStamp
                val dayKey = GuardDecisionEngine.currentDayKey(event.timeStamp)
                val dayMap = perDayLaunches.getOrPut(dayKey) { HashMap() }
                dayMap[pkg] = (dayMap[pkg] ?: 0) + 1
            } else if (isPause) {
                val startMs = activeStartByPkg.remove(pkg) ?: continue
                val delta = (event.timeStamp - startMs).coerceIn(0L, 6 * 3_600_000L)
                if (delta > 0L) {
                    val dayKey = GuardDecisionEngine.currentDayKey(startMs)
                    val dayMap = perDayDurations.getOrPut(dayKey) { HashMap() }
                    dayMap[pkg] = (dayMap[pkg] ?: 0L) + delta
                }
            }
        }

        // Attribute any currently foreground session up to nowMs (capped at 2 hours)
        activeStartByPkg.forEach { (pkg, startMs) ->
            val delta = (nowMs - startMs).coerceIn(0L, 2 * 3_600_000L)
            if (delta > 0L) {
                val dayKey = GuardDecisionEngine.currentDayKey(startMs)
                val dayMap = perDayDurations.getOrPut(dayKey) { HashMap() }
                dayMap[pkg] = (dayMap[pkg] ?: 0L) + delta
            }
        }
    }

    private fun collectFallbackDailyStats(
        usm: UsageStatsManager,
        buckets: List<DayBucket>,
        excludedPackages: Set<String>,
        perDayDurations: MutableMap<Int, MutableMap<String, Long>>
    ) {
        buckets.forEach { bucket ->
            val stats = runCatching {
                usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, bucket.startMs, bucket.endMs)
            }.getOrNull().orEmpty()
            val dayMap = perDayDurations.getOrPut(bucket.dayKey) { HashMap() }
            stats.forEach { st ->
                val pkg = st.packageName ?: return@forEach
                if (pkg in excludedPackages || pkg in GuardDecisionEngine.SETTINGS_PACKAGES) return@forEach
                if (st.totalTimeInForeground > 1_000L) {
                    dayMap[pkg] = maxOf(dayMap[pkg] ?: 0L, st.totalTimeInForeground)
                }
            }
        }
    }

    private fun resolvePackageLabel(pm: PackageManager, packageName: String): String {
        return runCatching {
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString().takeIf { it.isNotBlank() }
        }.getOrNull() ?: packageName.substringAfterLast('.').replaceFirstChar(Char::uppercase)
    }

    fun formatDurationShort(ms: Long): String {
        if (ms <= 0L) return "0m"
        val totalMinutes = ms / 60_000L
        if (totalMinutes == 0L) return "<1m"
        val hours = totalMinutes / 60L
        val mins = totalMinutes % 60L
        return if (hours > 0) "${hours}h ${mins}m" else "${mins}m"
    }

    fun buildRecommendations(
        usageAccessGranted: Boolean,
        appUsages: List<AppUsageStat>,
        events: List<GuardEventEntity>,
        lockedApps: Map<String, LockedAppEntity>,
        settings: GuardSettingsState,
        nowMs: Long = System.currentTimeMillis()
    ): List<StatsRecommendation> {
        val recs = ArrayList<StatsRecommendation>()

        if (!usageAccessGranted) {
            recs.add(
                StatsRecommendation(
                    id = "grant_usage",
                    title = "Enable Usage Access",
                    subtitle = "Unlock per-day screen time charts & app recommendations.",
                    actionLabel = "Allow",
                    action = RecommendationAction.GrantUsageAccess
                )
            )
        }

        val highUsageUnlocked = appUsages.firstOrNull { usage ->
            val existing = lockedApps[usage.packageName]
            val alreadyLocked = existing != null && GuardDecisionEngine.isAppActivelyLocked(existing, nowMs)
            !alreadyLocked && usage.usageMs >= 30 * 60_000L
        }
        if (highUsageUnlocked != null) {
            recs.add(
                StatsRecommendation(
                    id = "lock_high_usage_${highUsageUnlocked.packageName}",
                    title = "Lock ${highUsageUnlocked.appName}",
                    subtitle = "Used ${formatDurationShort(highUsageUnlocked.usageMs)} in selected period.",
                    actionLabel = "Lock 24h",
                    action = RecommendationAction.LockApp(
                        packageName = highUsageUnlocked.packageName,
                        appName = highUsageUnlocked.appName
                    )
                )
            )
        }

        val repeatedBlocked = events
            .filter { it.packageName != null && (it.eventType == GuardEventType.APP_BLOCKED || it.eventType == GuardEventType.SHORTS_BLOCKED || it.eventType == GuardEventType.REELS_BLOCKED) }
            .groupingBy { it.packageName!! }
            .eachCount()
            .maxByOrNull { it.value }

        if (repeatedBlocked != null && repeatedBlocked.value >= 2) {
            val label = lockedApps[repeatedBlocked.key]?.appName
                ?: repeatedBlocked.key.substringAfterLast('.').replaceFirstChar(Char::uppercase)
            recs.add(
                StatsRecommendation(
                    id = "calm_reset_${repeatedBlocked.key}",
                    title = "Break $label Loop",
                    subtitle = "${repeatedBlocked.value} blocked attempts detected — start Calm Mode.",
                    actionLabel = "Calm Mode",
                    action = RecommendationAction.OpenCalm
                )
            )
        }

        if (!settings.autoBlockNewBrowsers) {
            recs.add(
                StatsRecommendation(
                    id = "auto_block_browsers",
                    title = "Auto-Block New Browsers",
                    subtitle = "Prevent bypassing web filters with fresh browser installs.",
                    actionLabel = "Enable",
                    action = RecommendationAction.EnableAutoBlockBrowsers
                )
            )
        }

        if (recs.size < 2 && lockedApps.values.none { GuardDecisionEngine.isAppActivelyLocked(it, nowMs) }) {
            recs.add(
                StatsRecommendation(
                    id = "add_first_lock",
                    title = "Add Top Distractions",
                    subtitle = "Protect focus by adding high-temptation apps to Blocklist.",
                    actionLabel = "Blocklist",
                    action = RecommendationAction.OpenBlocklist
                )
            )
        }

        return recs.take(4)
    }
}
