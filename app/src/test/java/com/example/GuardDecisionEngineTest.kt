package com.example

import com.example.data.BlockedWebRuleEntity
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
            selfPackageName = "com.aistudio.selfguard.kestrel",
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
            selfPackageName = "com.aistudio.selfguard.kestrel",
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
            selfPackageName = "com.aistudio.selfguard.kestrel",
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
            selfPackageName = "com.aistudio.selfguard.kestrel",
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
            selfPackageName = "com.aistudio.selfguard.kestrel",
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
            selfPackageName = "com.aistudio.selfguard.kestrel",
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
    fun `challenge code generates grouped 16 char string`() {
        val code = GuardDecisionEngine.generateChallengeCode(16)
        assertEquals(19, code.length) // 16 chars + 3 dashes
        assertEquals(4, code.split("-").size)
    }
}
