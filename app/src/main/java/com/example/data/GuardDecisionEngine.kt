package com.example.data

import kotlin.math.max

sealed class GuardDecision {
    data object Allow : GuardDecision()
    data class BlockApp(
        val packageName: String,
        val appName: String,
        val lockedUntilMs: Long,
        val reason: String
    ) : GuardDecision()

    data class BlockShortForm(
        val platform: String,
        val packageName: String
    ) : GuardDecision()

    data class BlockSettingsTamper(
        val detail: String
    ) : GuardDecision()

    data class BlockPowerMenu(
        val detail: String
    ) : GuardDecision()

    data class BlockWebsiteInBrowser(
        val matchedPattern: String,
        val browserPackage: String
    ) : GuardDecision()

    data class DeviceLockdownActive(
        val lockdownUntilMs: Long
    ) : GuardDecision()
}

object GuardDecisionEngine {

    val SETTINGS_PACKAGES = setOf(
        "com.android.settings",
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.miui.securitycenter",
        "com.samsung.android.lool",
        "com.coloros.safecenter",
        "com.oplus.appdetail"
    )

    val BROWSER_PACKAGES = setOf(
        "com.android.chrome",
        "org.mozilla.firefox",
        "com.sec.android.app.sbrowser",
        "com.opera.browser",
        "com.opera.mini.native",
        "com.brave.browser",
        "com.microsoft.emmx",
        "com.duckduckgo.mobile.android",
        "com.UCMobile.intl",
        "org.chromium.webview_shell"
    )

    val TIKTOK_PACKAGES = setOf(
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.zhiliaoapp.musically.go"
    )

    val YOUTUBE_PACKAGES = setOf(
        "com.google.android.youtube",
        "app.revanced.android.youtube"
    )

    val FACEBOOK_PACKAGES = setOf(
        "com.facebook.katana",
        "com.facebook.lite"
    )

    val INSTAGRAM_PACKAGES = setOf(
        "com.instagram.android",
        "com.instagram.lite"
    )

    val SNAPCHAT_PACKAGES = setOf(
        "com.snapchat.android"
    )

    val DISTRACTION_PRESET_APPS = listOf(
        InstalledAppInfo("com.zhiliaoapp.musically", "TikTok", false, "Short Video"),
        InstalledAppInfo("com.ss.android.ugc.trill", "TikTok Global", false, "Short Video"),
        InstalledAppInfo("com.instagram.android", "Instagram", false, "Social & Reels"),
        InstalledAppInfo("com.facebook.katana", "Facebook", false, "Social & Reels"),
        InstalledAppInfo("com.google.android.youtube", "YouTube", false, "Video & Shorts"),
        InstalledAppInfo("com.snapchat.android", "Snapchat", false, "Social"),
        InstalledAppInfo("com.twitter.android", "X (Twitter)", false, "Social"),
        InstalledAppInfo("com.reddit.frontpage", "Reddit", false, "Forum")
    )

    val DEFAULT_WEB_RULES = listOf(
        BlockedWebRuleEntity(pattern = "tiktok.com", ruleType = WebRuleType.DOMAIN, category = "Short Video", isEnabled = true),
        BlockedWebRuleEntity(pattern = "youtube.com/shorts", ruleType = WebRuleType.KEYWORD, category = "Short Video", isEnabled = true),
        BlockedWebRuleEntity(pattern = "instagram.com/reels", ruleType = WebRuleType.KEYWORD, category = "Short Video", isEnabled = true),
        BlockedWebRuleEntity(pattern = "facebook.com/reel", ruleType = WebRuleType.KEYWORD, category = "Short Video", isEnabled = true),
        BlockedWebRuleEntity(pattern = "1.1.1.3", ruleType = WebRuleType.IP_ADDRESS, category = "Sample IP", isEnabled = false)
    )

    fun isMasterLockActive(settings: GuardSettingsState, nowMs: Long = System.currentTimeMillis()): Boolean {
        return settings.strictModeActive && settings.masterLockUntilMs > nowMs
    }

    fun isAppActivelyLocked(app: LockedAppEntity, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!app.isLocked) return false
        return app.lockedUntilMs == 0L || app.lockedUntilMs > nowMs
    }

    fun canUnlockOrModifyApp(app: LockedAppEntity, settings: GuardSettingsState, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!app.isLocked) return true
        val ruleStillActive = app.lockedUntilMs > nowMs
        if (app.isStrictLocked && ruleStillActive) return false
        if (isMasterLockActive(settings, nowMs)) return false
        return true
    }

    fun canDisableShield(settings: GuardSettingsState, nowMs: Long = System.currentTimeMillis()): Boolean {
        return !isMasterLockActive(settings, nowMs) && settings.lockdownUntilMs <= nowMs
    }

    fun currentMinuteOfDay(nowMs: Long = System.currentTimeMillis()): Int {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
        return cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
    }

    fun isWithinFocusSchedule(settings: GuardSettingsState, minuteOfDay: Int): Boolean {
        if (!settings.scheduleEnabled) return false
        val start = settings.scheduleStartMinutes.coerceIn(0, 1439)
        val end = settings.scheduleEndMinutes.coerceIn(0, 1439)
        if (start == end) return true
        return if (start < end) {
            minuteOfDay in start until end
        } else {
            // Overnight schedule (e.g., 22:00 to 07:00)
            minuteOfDay >= start || minuteOfDay < end
        }
    }

    fun formatMinuteOfDay(minuteOfDay: Int): String {
        val clamped = minuteOfDay.coerceIn(0, 1439)
        val h = clamped / 60
        val m = clamped % 60
        return String.format(java.util.Locale.US, "%02d:%02d", h, m)
    }

    fun generateChallengeCode(length: Int = 16): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val random = java.security.SecureRandom()
        return buildString(length) {
            repeat(length) { idx ->
                if (idx > 0 && idx % 4 == 0) append('-')
                append(alphabet[random.nextInt(alphabet.length)])
            }
        }
    }

    fun matchesBlockedHost(host: String, rules: List<BlockedWebRuleEntity>, nowMs: Long = System.currentTimeMillis()): BlockedWebRuleEntity? {
        val cleanHost = host.trim().lowercase().trimEnd('.')
        if (cleanHost.isEmpty()) return null
        return rules.firstOrNull { rule ->
            if (!rule.isEnabled) return@firstOrNull false
            if (rule.lockedUntilMs in 1..nowMs) return@firstOrNull false
            val p = normalizePattern(rule.pattern)
            when (rule.ruleType) {
                WebRuleType.DOMAIN -> cleanHost == p || cleanHost.endsWith(".$p")
                WebRuleType.KEYWORD -> cleanHost.contains(p)
                WebRuleType.IP_ADDRESS -> cleanHost == p
            }
        }
    }

    fun matchesBlockedIp(ip: String, rules: List<BlockedWebRuleEntity>, nowMs: Long = System.currentTimeMillis()): BlockedWebRuleEntity? {
        val cleanIp = ip.trim()
        if (cleanIp.isEmpty()) return null
        return rules.firstOrNull { rule ->
            rule.isEnabled &&
                rule.ruleType == WebRuleType.IP_ADDRESS &&
                (rule.lockedUntilMs == 0L || rule.lockedUntilMs > nowMs) &&
                rule.pattern.trim() == cleanIp
        }
    }

    fun findBlockedDomainInText(rawText: String, rules: List<BlockedWebRuleEntity>, nowMs: Long = System.currentTimeMillis()): BlockedWebRuleEntity? {
        val text = rawText.lowercase()
        if (text.isBlank()) return null
        return rules.firstOrNull { rule ->
            if (!rule.isEnabled) return@firstOrNull false
            if (rule.lockedUntilMs in 1..nowMs) return@firstOrNull false
            val p = normalizePattern(rule.pattern)
            p.length >= 3 && text.contains(p)
        }
    }

    fun normalizePattern(raw: String): String {
        return raw.trim()
            .lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .trimEnd('/')
    }

    fun isValidIpV4(input: String): Boolean {
        val parts = input.trim().split(".")
        if (parts.size != 4) return false
        return parts.all { part ->
            val num = part.toIntOrNull() ?: return@all false
            num in 0..255 && part == num.toString()
        }
    }

    fun evaluateWindowState(
        foregroundPackage: String,
        selfPackageName: String,
        visibleTexts: List<String>,
        visibleViewIds: List<String>,
        settings: GuardSettingsState,
        lockedApps: Map<String, LockedAppEntity>,
        webRules: List<BlockedWebRuleEntity>,
        nowMs: Long = System.currentTimeMillis(),
        minuteOfDay: Int = currentMinuteOfDay(nowMs)
    ): GuardDecision {
        // 0. If 5-minute device penalty lockdown is active, block everything except SelfGuard lock screen & phone dialer
        if (settings.lockdownUntilMs > nowMs &&
            foregroundPackage != selfPackageName &&
            foregroundPackage != "com.android.dialer" &&
            foregroundPackage != "com.google.android.dialer" &&
            foregroundPackage != "com.android.systemui"
        ) {
            return GuardDecision.DeviceLockdownActive(settings.lockdownUntilMs)
        }

        val combinedTextLower = visibleTexts.joinToString(" ").lowercase()
        val combinedIdsLower = visibleViewIds.joinToString(" ").lowercase()
        val scheduleActiveNow = isWithinFocusSchedule(settings, minuteOfDay)

        // 1. Anti-Power / Restart Menu Shield during active lock, schedule, or strict mode
        val hasActiveCommitment = isMasterLockActive(settings, nowMs) ||
            scheduleActiveNow ||
            lockedApps.values.any { isAppActivelyLocked(it, nowMs) }
        if (settings.antiPowerRestart && hasActiveCommitment &&
            (foregroundPackage == "android" || foregroundPackage == "com.android.systemui")
        ) {
            val isPowerDialog = (combinedTextLower.contains("power off") ||
                combinedTextLower.contains("restart") ||
                combinedTextLower.contains("reboot")) &&
                (combinedTextLower.contains("emergency") ||
                    combinedTextLower.contains("power") ||
                    combinedIdsLower.contains("global_actions"))
            if (isPowerDialog) {
                return GuardDecision.BlockPowerMenu("Power / Restart dialog intercepted during active SelfGuard lock")
            }
        }

        // 2. Anti-Settings View / Anti-Tamper for SelfGuard & Accessibility/Device Admin
        if (settings.antiSettingsView && hasActiveCommitment && foregroundPackage in SETTINGS_PACKAGES) {
            val mentionsSelfGuard = combinedTextLower.contains("selfguard") ||
                combinedTextLower.contains("self guard") ||
                combinedTextLower.contains(selfPackageName.lowercase())
            val mentionsTamperControls = combinedTextLower.contains("device admin") ||
                combinedTextLower.contains("deactivate") ||
                combinedTextLower.contains("force stop") ||
                combinedTextLower.contains("uninstall") ||
                combinedTextLower.contains("accessibility")
            if (mentionsSelfGuard && mentionsTamperControls) {
                return GuardDecision.BlockSettingsTamper("Blocked attempt to view or modify SelfGuard in System Settings")
            }
            if (mentionsSelfGuard && (combinedTextLower.contains("app info") || combinedTextLower.contains("storage"))) {
                return GuardDecision.BlockSettingsTamper("Blocked viewing SelfGuard App Info in Settings")
            }
        }

        // 3. Direct App Lock Check (timed lock OR active Focus Schedule)
        val lockedApp = lockedApps[foregroundPackage]
        if (lockedApp != null && (isAppActivelyLocked(lockedApp, nowMs) || scheduleActiveNow)) {
            return GuardDecision.BlockApp(
                packageName = lockedApp.packageName,
                appName = lockedApp.appName,
                lockedUntilMs = lockedApp.lockedUntilMs,
                reason = if (scheduleActiveNow) {
                    "${lockedApp.appName} is blocked during your Focus Schedule"
                } else {
                    "${lockedApp.appName} is currently locked by SelfGuard"
                }
            )
        }

        // 4. TikTok toggle block (even if not explicitly added to lockedApps)
        if (settings.blockTiktok && foregroundPackage in TIKTOK_PACKAGES) {
            return GuardDecision.BlockApp(
                packageName = foregroundPackage,
                appName = "TikTok",
                lockedUntilMs = settings.shortsLockUntilMs,
                reason = "TikTok is blocked by Short-Form Shield"
            )
        }

        // 5. Short-form feeds inside allowed apps (YouTube Shorts, Facebook Reels, Instagram Reels, Snapchat Spotlight)
        if (settings.blockYoutubeShorts && foregroundPackage in YOUTUBE_PACKAGES) {
            val inShorts = combinedIdsLower.contains("reel_watch_fragment") ||
                combinedIdsLower.contains("reel_recycler") ||
                combinedIdsLower.contains("shorts_player") ||
                combinedIdsLower.contains("reel_player") ||
                (combinedTextLower.contains("shorts") && combinedTextLower.contains("remix"))
            if (inShorts) {
                return GuardDecision.BlockShortForm("YouTube Shorts", foregroundPackage)
            }
        }

        if (settings.blockFacebookReels && foregroundPackage in FACEBOOK_PACKAGES) {
            val inReels = combinedIdsLower.contains("reels_viewer") ||
                combinedIdsLower.contains("fb_shorts") ||
                (combinedTextLower.contains("reels") && combinedTextLower.contains("follow") && combinedTextLower.contains("audio"))
            if (inReels) {
                return GuardDecision.BlockShortForm("Facebook Reels", foregroundPackage)
            }
        }

        if (settings.blockInstagramReels && foregroundPackage in INSTAGRAM_PACKAGES) {
            val inReels = combinedIdsLower.contains("clips_viewer") ||
                combinedIdsLower.contains("reels_viewer") ||
                (combinedTextLower.contains("reels") && combinedTextLower.contains("original audio"))
            if (inReels) {
                return GuardDecision.BlockShortForm("Instagram Reels", foregroundPackage)
            }
        }

        if (settings.blockSnapchatSpotlight && foregroundPackage in SNAPCHAT_PACKAGES) {
            val inSpotlight = combinedIdsLower.contains("spotlight") ||
                (combinedTextLower.contains("spotlight") && combinedTextLower.contains("subscribe"))
            if (inSpotlight) {
                return GuardDecision.BlockShortForm("Snapchat Spotlight", foregroundPackage)
            }
        }

        // 6. Browser URL / keyword inspection fallback
        if (foregroundPackage in BROWSER_PACKAGES) {
            val matchedRule = visibleTexts.firstNotNullOfOrNull { text ->
                if (text.contains(".") || text.contains("/")) {
                    findBlockedDomainInText(text, webRules, nowMs)
                } else {
                    null
                }
            }
            if (matchedRule != null) {
                return GuardDecision.BlockWebsiteInBrowser(matchedRule.pattern, foregroundPackage)
            }
        }

        return GuardDecision.Allow
    }

    fun formatRemainingTime(untilMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (untilMs <= 0L) return "Indefinite"
        val remaining = max(0L, untilMs - nowMs)
        if (remaining == 0L) return "Expired"
        val totalSeconds = remaining / 1000L
        val days = totalSeconds / 86400L
        val hours = (totalSeconds % 86400L) / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return when {
            days > 0 -> "${days}d ${hours}h ${minutes}m"
            hours > 0 -> "${hours}h ${minutes}m ${seconds}s"
            minutes > 0 -> "${minutes}m ${seconds}s"
            else -> "${seconds}s"
        }
    }
}
