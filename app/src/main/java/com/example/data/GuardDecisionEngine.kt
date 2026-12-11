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
        "com.samsung.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.oplus.packageinstaller",
        "com.coloros.packageinstaller",
        "com.vivo.packageinstaller",
        "com.huawei.packageinstaller",
        "com.miui.securitycenter",
        "com.miui.powerkeeper",
        "com.samsung.android.lool",
        "com.samsung.android.sm",
        "com.coloros.safecenter",
        "com.oplus.appdetail",
        "com.oplus.battery",
        "com.huawei.systemmanager",
        "com.oneplus.security",
        "com.vivo.permissionmanager",
        "com.iqoo.secure"
    )

    val PACKAGE_INSTALLER_PACKAGES = setOf(
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.oplus.packageinstaller",
        "com.coloros.packageinstaller",
        "com.vivo.packageinstaller",
        "com.huawei.packageinstaller"
    )

    val POWER_MENU_PACKAGES = setOf(
        "android",
        "com.android.systemui",
        "com.samsung.android.globalactions",
        "com.miui.globalactions",
        "com.oplus.globalactions",
        "com.coloros.globalactions"
    )

    val BROWSER_PACKAGES = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary",
        "org.mozilla.firefox",
        "org.mozilla.firefox_beta",
        "org.mozilla.focus",
        "com.sec.android.app.sbrowser",
        "com.sec.android.app.sbrowser.beta",
        "com.opera.browser",
        "com.opera.mini.native",
        "com.opera.gx",
        "com.brave.browser",
        "com.microsoft.emmx",
        "com.duckduckgo.mobile.android",
        "com.UCMobile.intl",
        "org.chromium.webview_shell",
        "com.kiwibrowser.browser",
        "com.vivaldi.browser",
        "mark.via.gp",
        "org.torproject.torbrowser",
        "us.spotco.fennec_dos",
        "com.yandex.browser",
        "com.mi.globalbrowser",
        "com.aloha.browser",
        "com.cloudmosa.puffinFree"
    )

    val CALM_ESSENTIAL_PACKAGES = setOf(
        "com.android.dialer",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.android.contacts",
        "com.google.android.contacts",
        "com.samsung.android.contacts",
        "com.android.deskclock",
        "com.google.android.deskclock",
        "com.sec.android.app.clockpackage",
        "com.android.mms",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.android.systemui",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller"
    )

    val DAILY_AFFIRMATIONS = listOf(
        "I choose clarity and long-term peace over short-lived impulse.",
        "Every urge passes in minutes; my focus compounds for years.",
        "Silence and stillness give me my attention back.",
        "I am in command of what enters my mind today.",
        "Small daily discipline builds unshakeable confidence.",
        "I protect my energy for the people and goals that truly matter.",
        "Comfort comes from keeping promises I made to myself.",
        "Attention is my most valuable asset — I guard it intentionally.",
        "Progress is built one calm, deliberate decision at a time.",
        "I step away from endless feeds and back into real life."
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

    val BUILTIN_NUDE_DOMAINS = setOf(
        "pornhub.com",
        "xvideos.com",
        "xnxx.com",
        "xhamster.com",
        "redtube.com",
        "youporn.com",
        "spankbang.com",
        "onlyfans.com",
        "chaturbate.com",
        "stripchat.com",
        "bongacams.com",
        "livejasmin.com",
        "rule34.xxx",
        "nhentai.net",
        "eporner.com",
        "tube8.com",
        "beeg.com",
        "brazzers.com"
    )

    fun matchesExplicitAdultHost(host: String): String? {
        val cleanHost = host.trim().lowercase().trimEnd('.')
        if (cleanHost.isEmpty()) return null
        return BUILTIN_NUDE_DOMAINS.firstOrNull { domain ->
            cleanHost == domain || cleanHost.endsWith(".$domain")
        }
    }

    fun isMasterLockActive(settings: GuardSettingsState, nowMs: Long = System.currentTimeMillis()): Boolean {
        return settings.strictModeActive && settings.masterLockUntilMs > nowMs
    }

    fun isCalmModeActive(settings: GuardSettingsState, nowMs: Long = System.currentTimeMillis()): Boolean {
        return settings.calmModeActive && settings.calmModeUntilMs > nowMs
    }

    fun computeStreakDays(streakStartMs: Long, nowMs: Long = System.currentTimeMillis()): Int {
        if (streakStartMs <= 0L || nowMs <= streakStartMs) return 0
        return ((nowMs - streakStartMs) / LockPresetDuration.DAY_MS).toInt()
    }

    fun formatStreakDuration(streakStartMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (streakStartMs <= 0L || nowMs <= streakStartMs) return "0d 0h"
        val elapsed = nowMs - streakStartMs
        val days = elapsed / LockPresetDuration.DAY_MS
        val hours = (elapsed % LockPresetDuration.DAY_MS) / LockPresetDuration.HOUR_MS
        val minutes = (elapsed % LockPresetDuration.HOUR_MS) / LockPresetDuration.MINUTE_MS
        return when {
            days > 0 -> "${days}d ${hours}h"
            hours > 0 -> "${hours}h ${minutes}m"
            else -> "${minutes}m"
        }
    }

    fun currentDayKey(nowMs: Long = System.currentTimeMillis()): Int {
        val cal = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
        val year = cal.get(java.util.Calendar.YEAR)
        val month = cal.get(java.util.Calendar.MONTH) + 1
        val day = cal.get(java.util.Calendar.DAY_OF_MONTH)
        return year * 10000 + month * 100 + day
    }

    fun affirmationForToday(nowMs: Long = System.currentTimeMillis(), offset: Int = 0): String {
        val dayIndex = (nowMs / LockPresetDuration.DAY_MS).toInt() + offset
        val idx = ((dayIndex % DAILY_AFFIRMATIONS.size) + DAILY_AFFIRMATIONS.size) % DAILY_AFFIRMATIONS.size
        return DAILY_AFFIRMATIONS[idx]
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
        val calmLocked = isCalmModeActive(settings, nowMs) && settings.calmPreventExit
        return !isMasterLockActive(settings, nowMs) && settings.lockdownUntilMs <= nowMs && !calmLocked
    }

    fun resolveScheduleTimeZone(timeZoneId: String): java.util.TimeZone {
        val trimmed = timeZoneId.trim()
        if (trimmed.isNotEmpty() && trimmed in java.util.TimeZone.getAvailableIDs()) {
            return java.util.TimeZone.getTimeZone(trimmed)
        }
        return java.util.TimeZone.getDefault()
    }

    fun currentMinuteOfDay(
        nowMs: Long = System.currentTimeMillis(),
        timeZoneId: String = ""
    ): Int {
        val tz = resolveScheduleTimeZone(timeZoneId)
        val cal = java.util.Calendar.getInstance(tz).apply { timeInMillis = nowMs }
        return cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
    }

    fun formatTimeZoneSummary(
        timeZoneId: String,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val tz = resolveScheduleTimeZone(timeZoneId)
        val offsetMins = tz.getOffset(nowMs) / 60_000
        val sign = if (offsetMins >= 0) "+" else "-"
        val absMins = kotlin.math.abs(offsetMins)
        val offsetStr = String.format(
            java.util.Locale.US,
            "UTC%s%02d:%02d",
            sign,
            absMins / 60,
            absMins % 60
        )
        val cal = java.util.Calendar.getInstance(tz).apply { timeInMillis = nowMs }
        val localClock = String.format(
            java.util.Locale.US,
            "%02d:%02d",
            cal.get(java.util.Calendar.HOUR_OF_DAY),
            cal.get(java.util.Calendar.MINUTE)
        )
        return "${tz.id} ($offsetStr) • $localClock"
    }

    fun formatDaysMask(daysMask: Int): String {
        val mask = daysMask.coerceIn(1, 127)
        if (mask == 127) return "Every day"
        if (mask == 62) return "Mon–Fri"
        if (mask == 65) return "Weekends"
        val names = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        return names.filterIndexed { idx, _ -> (mask and (1 shl idx)) != 0 }.joinToString(", ")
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

    fun isWithinFocusScheduleAt(
        settings: GuardSettingsState,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (!settings.scheduleEnabled) return false
        val tz = resolveScheduleTimeZone(settings.scheduleTimeZoneId)
        val cal = java.util.Calendar.getInstance(tz).apply { timeInMillis = nowMs }
        val minuteOfDay = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
        val todayIdx = (cal.get(java.util.Calendar.DAY_OF_WEEK) - java.util.Calendar.SUNDAY).coerceIn(0, 6)
        val mask = settings.scheduleDaysMask.coerceIn(1, 127)
        val start = settings.scheduleStartMinutes.coerceIn(0, 1439)
        val end = settings.scheduleEndMinutes.coerceIn(0, 1439)
        if (start == end) {
            return (mask and (1 shl todayIdx)) != 0
        }
        return if (start < end) {
            (mask and (1 shl todayIdx)) != 0 && minuteOfDay in start until end
        } else {
            // Overnight window crossing midnight in user's timezone:
            // >= start checks today's weekday bit; < end checks yesterday's weekday bit.
            if (minuteOfDay >= start) {
                (mask and (1 shl todayIdx)) != 0
            } else if (minuteOfDay < end) {
                val yesterdayIdx = (todayIdx + 6) % 7
                (mask and (1 shl yesterdayIdx)) != 0
            } else {
                false
            }
        }
    }

    fun isBlockingActiveNow(
        settings: GuardSettingsState,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (settings.lockdownUntilMs > nowMs ||
            isMasterLockActive(settings, nowMs) ||
            isCalmModeActive(settings, nowMs)
        ) {
            return true
        }
        if (!settings.shieldEnabled) return false
        if (settings.scheduleEnabled && settings.scheduleBlockOnlyDuringWindow) {
            return isWithinFocusScheduleAt(settings, nowMs)
        }
        return true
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

    fun normalizeDomainPattern(raw: String): String {
        return normalizePattern(raw)
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringBefore(':')
            .trim('.')
    }

    fun normalizeIpPattern(raw: String): String {
        return raw.trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
            .substringBefore(':')
            .trim()
    }

    fun isValidIpV4(input: String): Boolean {
        val parts = input.trim().split(".")
        if (parts.size != 4) return false
        return parts.all { part ->
            val num = part.toIntOrNull() ?: return@all false
            num in 0..255 && part == num.toString()
        }
    }

    fun isSafeRoutableIpV4(input: String): Boolean {
        if (!isValidIpV4(input)) return false
        val clean = input.trim()
        if (clean == "0.0.0.0" || clean == "255.255.255.255") return false
        if (clean.startsWith("127.")) return false
        if (clean == "10.10.10.2" || clean == "10.10.10.10") return false
        return true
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
        minuteOfDay: Int? = null,
        hasPendingCooldowns: Boolean = false,
        calmSafeSystemPackages: Set<String> = emptySet(),
        allowBatteryGrantFlow: Boolean = false
    ): GuardDecision {
        // 0. If device penalty lockdown is active, block everything except SelfGuard lock screen & phone dialer
        if (settings.lockdownUntilMs > nowMs &&
            foregroundPackage != selfPackageName &&
            foregroundPackage != "com.android.dialer" &&
            foregroundPackage != "com.google.android.dialer" &&
            foregroundPackage != "com.android.systemui"
        ) {
            return GuardDecision.DeviceLockdownActive(settings.lockdownUntilMs)
        }

        val calmActive = isCalmModeActive(settings, nowMs)
        val masterLocked = isMasterLockActive(settings, nowMs)

        // If the master switch is turned OFF (and neither Calm Mode nor Strict Commitment is active), allow normal usage.
        if (!settings.shieldEnabled && !calmActive && !masterLocked) {
            return GuardDecision.Allow
        }

        val combinedTextLower = visibleTexts.joinToString(" ").lowercase()
        val combinedIdsLower = visibleViewIds.joinToString(" ").lowercase()
        val scheduleActiveNow = if (minuteOfDay != null) {
            isWithinFocusSchedule(settings, minuteOfDay)
        } else {
            isWithinFocusScheduleAt(settings, nowMs)
        }

        // Exact Time-Based Block mode: outside the user's scheduled timezone window,
        // routine blocking pauses cleanly unless Calm Mode, Strict Lock, or pending cooldowns require protection.
        val pausedOutsideSchedule = settings.scheduleEnabled &&
            settings.scheduleBlockOnlyDuringWindow &&
            !scheduleActiveNow &&
            !calmActive &&
            !masterLocked
        if (pausedOutsideSchedule && !hasPendingCooldowns) {
            return GuardDecision.Allow
        }

        val hasActiveCommitment = masterLocked ||
            calmActive ||
            scheduleActiveNow ||
            hasPendingCooldowns ||
            (!pausedOutsideSchedule && lockedApps.values.any { isAppActivelyLocked(it, nowMs) })
        val activeProtectionScope = (!pausedOutsideSchedule && settings.shieldEnabled) || hasActiveCommitment

        // 1. Anti-Power / Shutdown / Restart Menu Shield across Stock, Samsung, Xiaomi, OPPO/OnePlus
        val isPowerHost = foregroundPackage in POWER_MENU_PACKAGES ||
            foregroundPackage.contains("globalactions", ignoreCase = true)
        if (settings.antiPowerRestart && activeProtectionScope && isPowerHost) {
            val hasPowerOption = combinedTextLower.contains("power off") ||
                combinedTextLower.contains("shut down") ||
                combinedTextLower.contains("shutdown") ||
                combinedTextLower.contains("restart") ||
                combinedTextLower.contains("reboot")
            val hasPowerContext = combinedTextLower.contains("emergency") ||
                combinedTextLower.contains("power") ||
                combinedTextLower.contains("restart") ||
                combinedTextLower.contains("reboot") ||
                combinedTextLower.contains("lockdown") ||
                combinedIdsLower.contains("global_actions") ||
                combinedIdsLower.contains("power")
            if (hasPowerOption && hasPowerContext) {
                return GuardDecision.BlockPowerMenu("Power / Restart dialog intercepted by AmarGuard shield")
            }
        }

        // 2. Anti-Settings View / Anti-Uninstall / Anti-Force-Stop / Anti-Battery-Tamper
        if (settings.antiSettingsView && activeProtectionScope && foregroundPackage in SETTINGS_PACKAGES) {
            val mentionsSelfGuard = combinedTextLower.contains("amarguard") ||
                combinedTextLower.contains("amar guard") ||
                combinedTextLower.contains("selfguard") ||
                combinedTextLower.contains("self guard") ||
                combinedTextLower.contains(selfPackageName.lowercase())
            if (mentionsSelfGuard) {
                if (foregroundPackage in PACKAGE_INSTALLER_PACKAGES) {
                    return GuardDecision.BlockSettingsTamper("Blocked attempt to uninstall AmarGuard")
                }

                val isBatteryPromptOnly = allowBatteryGrantFlow &&
                    ((combinedTextLower.contains("always run") && combinedTextLower.contains("background")) ||
                        combinedTextLower.contains("stop optimizing battery usage") ||
                        combinedTextLower.contains("ignore battery"))
                if (!isBatteryPromptOnly) {
                    val mentionsTamperControls = combinedTextLower.contains("device admin") ||
                        combinedTextLower.contains("deactivate") ||
                        combinedTextLower.contains("force stop") ||
                        combinedTextLower.contains("uninstall") ||
                        combinedTextLower.contains("accessibility") ||
                        combinedTextLower.contains("clear data") ||
                        combinedTextLower.contains("clear storage") ||
                        combinedTextLower.contains("battery") ||
                        combinedTextLower.contains("restricted") ||
                        combinedTextLower.contains("optimize") ||
                        combinedTextLower.contains("background")
                    if (mentionsTamperControls) {
                        return GuardDecision.BlockSettingsTamper("Blocked attempt to stop, uninstall, restrict battery, or modify AmarGuard in Settings")
                    }
                    if (combinedTextLower.contains("app info") ||
                        combinedTextLower.contains("storage") ||
                        combinedTextLower.contains("permissions")
                    ) {
                        return GuardDecision.BlockSettingsTamper("Blocked viewing AmarGuard App Info in Settings")
                    }
                }
            }
        }

        // 2b. Calm Mode: block nearly every app except SelfGuard, essentials, launcher/IME, and user's allowed list
        if (calmActive &&
            foregroundPackage != selfPackageName &&
            foregroundPackage !in CALM_ESSENTIAL_PACKAGES &&
            foregroundPackage !in calmSafeSystemPackages &&
            foregroundPackage !in settings.calmAllowedPackages
        ) {
            if (foregroundPackage in SETTINGS_PACKAGES) {
                if (settings.calmPreventExit) {
                    return GuardDecision.BlockSettingsTamper("Settings locked while Calm Mode Prevent Exit is active")
                }
            } else {
                val blockedTitle = lockedApps[foregroundPackage]?.appName
                    ?: foregroundPackage.substringAfterLast('.').replaceFirstChar(Char::uppercase)
                return GuardDecision.BlockApp(
                    packageName = foregroundPackage,
                    appName = blockedTitle,
                    lockedUntilMs = settings.calmModeUntilMs,
                    reason = "Calm Mode is active. Only your allowed apps are open."
                )
            }
        }

        // Outside scheduled window with pending cooldowns only: skip routine app/shorts/web blocking
        if (pausedOutsideSchedule) {
            return GuardDecision.Allow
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
                    "${lockedApp.appName} is currently locked by AmarGuard"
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
