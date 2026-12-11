package com.example

import com.example.data.AppThemeColor
import com.example.data.BlockedWebRuleEntity
import com.example.data.DnsFilterProfile
import com.example.data.GuardDecision
import com.example.data.GuardDecisionEngine
import com.example.data.GuardSettingsState
import com.example.data.LockedAppEntity
import com.example.data.WebRuleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuardDecisionEngineTest {

    @Test
    fun `blocks locked app when timer is active`() {
        val now = 1_000_000L
        val lockedApps = mapOf(
            "com.instagram.android" to LockedAppEntity(
                packageName = "com.instagram.android",
                appName = "Instagram",
                isLocked = true,
                lockedUntilMs = now + 86_400_000L,
                isStrictLocked = true
            )
        )
        val decision = GuardDecisionEngine.evaluateWindowState(
            foregroundPackage = "com.instagram.android",
            selfPackageName = "com.amarguard.rakinisawsome",
            visibleTexts = emptyList(),
            visibleViewIds = emptyList(),
            settings = GuardSettingsState(),
            lockedApps = lockedApps,
            webRules = emptyList(),
            nowMs = now
        )
        assertTrue(decision is GuardDecision.BlockApp)
        assertEquals("Instagram", (decision as GuardDecision.BlockApp).appName)
    }

    @Test
    fun `strict lock prevents early unlock while active`() {
        val now = 1_000_000L
        val app = LockedAppEntity(
            packageName = "com.zhiliaoapp.musically",
            appName = "TikTok",
            isLocked = true,
            lockedUntilMs = now + 7 * 86_400_000L,
            isStrictLocked = true
        )
        assertFalse(GuardDecisionEngine.canUnlockOrModifyApp(app, GuardSettingsState(), now))
        assertTrue(GuardDecisionEngine.canUnlockOrModifyApp(app, GuardSettingsState(), now + 8 * 86_400_000L))
    }

    @Test
    fun `detects youtube shorts and facebook reels inside allowed apps`() {
        val now = 1_000_000L
        val settings = GuardSettingsState(blockYoutubeShorts = true, blockFacebookReels = true)

        val ytDecision = GuardDecisionEngine.evaluateWindowState(
            foregroundPackage = "com.google.android.youtube",
            selfPackageName = "com.amarguard.rakinisawsome",
            visibleTexts = listOf("Shorts", "Remix"),
            visibleViewIds = listOf("com.google.android.youtube:id/reel_watch_fragment_root"),
            settings = settings,
            lockedApps = emptyMap(),
            webRules = emptyList(),
            nowMs = now
        )
        assertTrue(ytDecision is GuardDecision.BlockShortForm)
        assertEquals("YouTube Shorts", (ytDecision as GuardDecision.BlockShortForm).platform)

        val fbDecision = GuardDecisionEngine.evaluateWindowState(
            foregroundPackage = "com.facebook.katana",
            selfPackageName = "com.amarguard.rakinisawsome",
            visibleTexts = listOf("Reels"),
            visibleViewIds = listOf("com.facebook.katana:id/reels_viewer_container"),
            settings = settings,
            lockedApps = emptyMap(),
            webRules = emptyList(),
            nowMs = now
        )
        assertTrue(fbDecision is GuardDecision.BlockShortForm)
        assertEquals("Facebook Reels", (fbDecision as GuardDecision.BlockShortForm).platform)
    }

    @Test
    fun `blocks viewing SelfGuard in settings and blocks power menu during active lock`() {
        val now = 1_000_000L
        val settings = GuardSettingsState(
            antiSettingsView = true,
            antiPowerRestart = true,
            strictModeActive = true,
            masterLockUntilMs = now + 3_600_000L
        )

        val settingsDecision = GuardDecisionEngine.evaluateWindowState(
            foregroundPackage = "com.android.settings",
            selfPackageName = "com.amarguard.rakinisawsome",
            visibleTexts = listOf("SelfGuard", "Deactivate this device admin app"),
            visibleViewIds = emptyList(),
            settings = settings,
            lockedApps = emptyMap(),
            webRules = emptyList(),
            nowMs = now
        )
        assertTrue(settingsDecision is GuardDecision.BlockSettingsTamper)

        val powerDecision = GuardDecisionEngine.evaluateWindowState(
            foregroundPackage = "com.android.systemui",
            selfPackageName = "com.amarguard.rakinisawsome",
            visibleTexts = listOf("Power off", "Restart", "Emergency"),
            visibleViewIds = listOf("android:id/global_actions"),
            settings = settings,
            lockedApps = emptyMap(),
            webRules = emptyList(),
            nowMs = now
        )
        assertTrue(powerDecision is GuardDecision.BlockPowerMenu)
    }

    @Test
    fun `matches blocked domains subdomains and ip addresses`() {
        val rules = listOf(
            BlockedWebRuleEntity(id = 1, pattern = "reddit.com", ruleType = WebRuleType.DOMAIN, isEnabled = true),
            BlockedWebRuleEntity(id = 2, pattern = "198.51.100.4", ruleType = WebRuleType.IP_ADDRESS, isEnabled = true)
        )
        assertNotNull(GuardDecisionEngine.matchesBlockedHost("old.reddit.com", rules))
        assertNull(GuardDecisionEngine.matchesBlockedHost("example.com", rules))
        assertNotNull(GuardDecisionEngine.matchesBlockedIp("198.51.100.4", rules))
        assertTrue(GuardDecisionEngine.isValidIpV4("198.51.100.4"))
        assertFalse(GuardDecisionEngine.isValidIpV4("999.1.1.1"))
    }

    @Test
    fun `enforces 5 minute lockdown across non-self packages`() {
        val now = 1_000_000L
        val settings = GuardSettingsState(lockdownUntilMs = now + 300_000L)
        val decision = GuardDecisionEngine.evaluateWindowState(
            foregroundPackage = "com.android.chrome",
            selfPackageName = "com.amarguard.rakinisawsome",
            visibleTexts = emptyList(),
            visibleViewIds = emptyList(),
            settings = settings,
            lockedApps = emptyMap(),
            webRules = emptyList(),
            nowMs = now
        )
        assertTrue(decision is GuardDecision.DeviceLockdownActive)
    }

    @Test
    fun `focus schedule enforces daytime and overnight windows`() {
        val workSchedule = GuardSettingsState(
            scheduleEnabled = true,
            scheduleStartMinutes = 9 * 60,
            scheduleEndMinutes = 17 * 60
        )
        assertTrue(GuardDecisionEngine.isWithinFocusSchedule(workSchedule, 12 * 60))
        assertFalse(GuardDecisionEngine.isWithinFocusSchedule(workSchedule, 20 * 60))

        val nightSchedule = GuardSettingsState(
            scheduleEnabled = true,
            scheduleStartMinutes = 22 * 60,
            scheduleEndMinutes = 7 * 60
        )
        assertTrue(GuardDecisionEngine.isWithinFocusSchedule(nightSchedule, 23 * 60))
        assertTrue(GuardDecisionEngine.isWithinFocusSchedule(nightSchedule, 2 * 60))
        assertFalse(GuardDecisionEngine.isWithinFocusSchedule(nightSchedule, 14 * 60))
    }

    @Test
    fun `timezone-aware schedule blocks exact window only in user timezone`() {
        // 2026-12-10 (Thursday) at 09:30 UTC == 15:30 in Asia/Dhaka (UTC+06:00), 04:30 in America/New_York (UTC-05:00)
        val utcCal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            set(2026, java.util.Calendar.DECEMBER, 10, 9, 30, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val instantMs = utcCal.timeInMillis

        val dhakaExact = GuardSettingsState(
            shieldEnabled = true,
            blockTiktok = true,
            scheduleEnabled = true,
            scheduleStartMinutes = 15 * 60 + 15, // 15:15
            scheduleEndMinutes = 16 * 60 + 0,    // 16:00
            scheduleDaysMask = 1 shl 4,          // Thursday only (Sun=0..Thu=4)
            scheduleTimeZoneId = "Asia/Dhaka",
            scheduleBlockOnlyDuringWindow = true
        )
        assertTrue(GuardDecisionEngine.isWithinFocusScheduleAt(dhakaExact, instantMs))
        assertTrue(GuardDecisionEngine.isBlockingActiveNow(dhakaExact, instantMs))

        // Inside Dhaka window -> TikTok is blocked
        val blockedDecision = GuardDecisionEngine.evaluateWindowState(
            foregroundPackage = "com.zhiliaoapp.musically",
            selfPackageName = "com.amarguard.rakinisawsome",
            visibleTexts = emptyList(),
            visibleViewIds = emptyList(),
            settings = dhakaExact,
            lockedApps = emptyMap(),
            webRules = emptyList(),
            nowMs = instantMs
        )
        assertTrue(blockedDecision is GuardDecision.BlockApp)

        // Same UTC instant in America/New_York (04:30) is OUTSIDE 15:15–16:00 -> paused & allowed!
        val nyExact = dhakaExact.copy(scheduleTimeZoneId = "America/New_York")
        assertFalse(GuardDecisionEngine.isWithinFocusScheduleAt(nyExact, instantMs))
        assertFalse(GuardDecisionEngine.isBlockingActiveNow(nyExact, instantMs))

        val allowedDecision = GuardDecisionEngine.evaluateWindowState(
            foregroundPackage = "com.zhiliaoapp.musically",
            selfPackageName = "com.amarguard.rakinisawsome",
            visibleTexts = emptyList(),
            visibleViewIds = emptyList(),
            settings = nyExact,
            lockedApps = emptyMap(),
            webRules = emptyList(),
            nowMs = instantMs
        )
        assertTrue(allowedDecision is GuardDecision.Allow)
    }

    @Test
    fun `overnight timezone schedule respects starting weekday across midnight`() {
        // Friday 2026-12-11 23:00 Asia/Dhaka == 17:00 UTC on Dec 11
        // Saturday 2026-12-12 02:30 Asia/Dhaka == 20:30 UTC on Dec 11
        val satEarlyCal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Dhaka")).apply {
            set(2026, java.util.Calendar.DECEMBER, 12, 2, 30, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val fridayOnlyNight = GuardSettingsState(
            scheduleEnabled = true,
            scheduleStartMinutes = 22 * 60 + 30, // 22:30
            scheduleEndMinutes = 6 * 60 + 15,    // 06:15 next morning
            scheduleDaysMask = 1 shl 5,          // Friday only
            scheduleTimeZoneId = "Asia/Dhaka",
            scheduleBlockOnlyDuringWindow = true
        )
        assertTrue(GuardDecisionEngine.isWithinFocusScheduleAt(fridayOnlyNight, satEarlyCal.timeInMillis))

        // Saturday 06:15 exact end minute is exclusive -> no longer inside window
        satEarlyCal.set(java.util.Calendar.HOUR_OF_DAY, 6)
        satEarlyCal.set(java.util.Calendar.MINUTE, 15)
        assertFalse(GuardDecisionEngine.isWithinFocusScheduleAt(fridayOnlyNight, satEarlyCal.timeInMillis))
    }

    @Test
    fun `challenge code generates grouped 16 char string`() {
        val code = GuardDecisionEngine.generateChallengeCode(16)
        assertEquals(19, code.length) // 16 chars + 3 dashes
        assertEquals(4, code.split("-").size)
    }

    @Test
    fun `blocks battery restriction or force stop attempts during pending cooldown`() {
        val now = 1_000_000L
        val settings = GuardSettingsState(antiSettingsView = true)
        val decision = GuardDecisionEngine.evaluateWindowState(
            foregroundPackage = "com.android.settings",
            selfPackageName = "com.amarguard.rakinisawsome",
            visibleTexts = listOf("SelfGuard", "App battery usage", "Restricted"),
            visibleViewIds = emptyList(),
            settings = settings,
            lockedApps = emptyMap(),
            webRules = emptyList(),
            nowMs = now,
            hasPendingCooldowns = true
        )
        assertTrue(decision is GuardDecision.BlockSettingsTamper)
    }

    @Test
    fun `calm mode blocks distracting apps while keeping allowed apps open`() {
        val now = 1_000_000L
        val settings = GuardSettingsState(
            calmModeActive = true,
            calmModeUntilMs = now + 1_800_000L,
            calmPreventExit = true,
            calmAllowedPackages = setOf("com.spotify.music")
        )

        val blocked = GuardDecisionEngine.evaluateWindowState(
            foregroundPackage = "com.instagram.android",
            selfPackageName = "com.amarguard.rakinisawsome",
            visibleTexts = emptyList(),
            visibleViewIds = emptyList(),
            settings = settings,
            lockedApps = emptyMap(),
            webRules = emptyList(),
            nowMs = now
        )
        assertTrue(blocked is GuardDecision.BlockApp)

        val allowedUserApp = GuardDecisionEngine.evaluateWindowState(
            foregroundPackage = "com.spotify.music",
            selfPackageName = "com.amarguard.rakinisawsome",
            visibleTexts = emptyList(),
            visibleViewIds = emptyList(),
            settings = settings,
            lockedApps = emptyMap(),
            webRules = emptyList(),
            nowMs = now
        )
        assertTrue(allowedUserApp is GuardDecision.Allow)

        val settingsLocked = GuardDecisionEngine.evaluateWindowState(
            foregroundPackage = "com.android.settings",
            selfPackageName = "com.amarguard.rakinisawsome",
            visibleTexts = emptyList(),
            visibleViewIds = emptyList(),
            settings = settings,
            lockedApps = emptyMap(),
            webRules = emptyList(),
            nowMs = now
        )
        assertTrue(settingsLocked is GuardDecision.BlockSettingsTamper)
        assertFalse(GuardDecisionEngine.canDisableShield(settings, now))
    }

    @Test
    fun `streak calculation and affirmations produce stable output`() {
        val start = 1_000_000L
        val threeDaysLater = start + 3 * 86_400_000L + 5 * 3_600_000L
        assertEquals(3, GuardDecisionEngine.computeStreakDays(start, threeDaysLater))
        assertEquals("3d 5h", GuardDecisionEngine.formatStreakDuration(start, threeDaysLater))
        assertTrue(GuardDecisionEngine.affirmationForToday(threeDaysLater, 0).isNotBlank())
    }

    @Test
    fun `blocks package installer uninstall and oem power menu whenever shieldEnabled without master lock`() {
        val now = 1_000_000L
        val settings = GuardSettingsState(
            shieldEnabled = true,
            antiSettingsView = true,
            antiPowerRestart = true,
            strictModeActive = false,
            masterLockUntilMs = 0L
        )

        val uninstallDecision = GuardDecisionEngine.evaluateWindowState(
            foregroundPackage = "com.samsung.android.packageinstaller",
            selfPackageName = "com.amarguard.rakinisawsome",
            visibleTexts = listOf("SelfGuard", "Do you want to uninstall this app?"),
            visibleViewIds = emptyList(),
            settings = settings,
            lockedApps = emptyMap(),
            webRules = emptyList(),
            nowMs = now
        )
        assertTrue(uninstallDecision is GuardDecision.BlockSettingsTamper)

        val powerDecision = GuardDecisionEngine.evaluateWindowState(
            foregroundPackage = "com.samsung.android.globalactions",
            selfPackageName = "com.amarguard.rakinisawsome",
            visibleTexts = listOf("Power off", "Restart"),
            visibleViewIds = emptyList(),
            settings = settings,
            lockedApps = emptyMap(),
            webRules = emptyList(),
            nowMs = now
        )
        assertTrue(powerDecision is GuardDecision.BlockPowerMenu)

        val batteryGrantAllowed = GuardDecisionEngine.evaluateWindowState(
            foregroundPackage = "com.android.settings",
            selfPackageName = "com.amarguard.rakinisawsome",
            visibleTexts = listOf("Let SelfGuard always run in background?"),
            visibleViewIds = emptyList(),
            settings = settings,
            lockedApps = emptyMap(),
            webRules = emptyList(),
            nowMs = now,
            allowBatteryGrantFlow = true
        )
        assertTrue(batteryGrantAllowed is GuardDecision.Allow)
    }

    @Test
    fun `cleanbrowsing dns profile is default with fallback and logo theme is default`() {
        val defaults = GuardSettingsState()
        assertEquals(DnsFilterProfile.CLEANBROWSING_FAMILY, defaults.dnsFilterProfile)
        assertEquals(AppThemeColor.TANGERINE, defaults.themeColor)
        assertFalse(defaults.termsAccepted)
        assertFalse(defaults.permissionsSkipped)

        val chain = DnsFilterProfile.CLEANBROWSING_FAMILY.resolveUpstreamChain()
        assertEquals(
            listOf("185.228.168.168", "185.228.169.168", "1.1.1.3", "1.0.0.3"),
            chain
        )
        assertEquals("185.228.168.10", DnsFilterProfile.CLEANBROWSING_ADULT.primaryIp)
    }
}
