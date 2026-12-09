package com.example

import com.example.data.AppUsageStat
import com.example.data.GuardEventEntity
import com.example.data.GuardEventType
import com.example.data.GuardSettingsState
import com.example.data.LockedAppEntity
import com.example.data.RecommendationAction
import com.example.data.UsageAnalyticsHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UsageAnalyticsHelperTest {

    @Test
    fun buildDayBuckets_returnsChronologicalBucketsWithTodayLast() {
        val nowMs = 1_765_000_000_000L
        val buckets = UsageAnalyticsHelper.buildDayBuckets(nowMs = nowMs, days = 14)

        assertEquals(14, buckets.size)
        assertEquals("Today", buckets.last().shortLabel)
        assertEquals("Yest", buckets[buckets.size - 2].shortLabel)
        for (i in 0 until buckets.lastIndex) {
            assertTrue(buckets[i].startMs < buckets[i + 1].startMs)
        }
    }

    @Test
    fun formatDurationShort_formatsZeroSubMinuteMinutesAndHours() {
        assertEquals("0m", UsageAnalyticsHelper.formatDurationShort(0L))
        assertEquals("<1m", UsageAnalyticsHelper.formatDurationShort(25_000L))
        assertEquals("45m", UsageAnalyticsHelper.formatDurationShort(45 * 60_000L))
        assertEquals("2h 15m", UsageAnalyticsHelper.formatDurationShort((2 * 60 + 15) * 60_000L))
    }

    @Test
    fun buildRecommendations_includesUsageOptInHighUsageLockAndRepeatedBlockCalm() {
        val now = 1_765_000_000_000L
        val usages = listOf(
            AppUsageStat("com.social.demo", "Demo Social", usageMs = 95 * 60_000L, launchCount = 12),
            AppUsageStat("com.locked.demo", "Locked App", usageMs = 120 * 60_000L, launchCount = 20)
        )
        val lockedApps = mapOf(
            "com.locked.demo" to LockedAppEntity(
                packageName = "com.locked.demo",
                appName = "Locked App",
                isLocked = true,
                lockedUntilMs = now + 86_400_000L
            )
        )
        val events = listOf(
            GuardEventEntity(
                eventType = GuardEventType.SHORTS_BLOCKED,
                title = "Shorts Blocked",
                detail = "Blocked",
                packageName = "com.google.android.youtube",
                timestampMs = now - 60_000L
            ),
            GuardEventEntity(
                eventType = GuardEventType.SHORTS_BLOCKED,
                title = "Shorts Blocked",
                detail = "Blocked",
                packageName = "com.google.android.youtube",
                timestampMs = now - 30_000L
            )
        )

        val recs = UsageAnalyticsHelper.buildRecommendations(
            usageAccessGranted = false,
            appUsages = usages,
            events = events,
            lockedApps = lockedApps,
            settings = GuardSettingsState(autoBlockNewBrowsers = false),
            nowMs = now
        )

        assertTrue(recs.any { it.action is RecommendationAction.GrantUsageAccess })
        assertTrue(recs.any { it.action == RecommendationAction.LockApp("com.social.demo", "Demo Social") })
        assertTrue(recs.none { it.action == RecommendationAction.LockApp("com.locked.demo", "Locked App") })
        assertTrue(recs.any { it.action is RecommendationAction.OpenCalm })
        assertTrue(recs.any { it.action is RecommendationAction.EnableAutoBlockBrowsers })
    }
}
