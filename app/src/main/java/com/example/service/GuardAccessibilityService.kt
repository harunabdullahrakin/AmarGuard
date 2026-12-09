package com.example.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.SelfGuardApplication
import com.example.data.GuardDecision
import com.example.data.GuardDecisionEngine
import com.example.data.GuardEventType
import com.example.data.GuardRuntimeSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class GuardAccessibilityService : AccessibilityService() {

    private data class EventPayload(
        val packageName: String?,
        val texts: List<String>,
        val viewIds: List<String>,
        val eventType: Int
    )

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val inspectionChannel = Channel<EventPayload?>(capacity = Channel.CONFLATED)
    private var workerJob: Job? = null
    private var watchdogJob: Job? = null

    @Volatile
    private var lastServiceCheckMs = 0L

    @Volatile
    private var lastContentEventMs = 0L

    @Volatile
    private var lastContentEventPkg: String? = null

    @Volatile
    private var lastInspectionCompletedMs = 0L

    @Volatile
    private var cachedBatteryIgnored = false

    @Volatile
    private var lastBatteryCheckMs = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        GuardForegroundService.ensureRunning(this)
        startInspectionWorker()
        startActiveWindowWatchdog()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val evt = event ?: return
        val evtPkg = evt.packageName?.toString()?.takeIf { it.isNotBlank() }

        // Fast-path: never scrape or block AmarGuard's own UI on the main thread
        if (evtPkg == packageName) return

        val evtType = evt.eventType
        val now = System.currentTimeMillis()
        // Throttle rapid TYPE_WINDOW_CONTENT_CHANGED events (e.g. scrolling at 60-120fps)
        if (evtType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (evtPkg == lastContentEventPkg && (now - lastContentEventMs) < 250L) {
                return
            }
            lastContentEventPkg = evtPkg
            lastContentEventMs = now
        }

        // Snapshot lightweight event strings immediately on callback thread (AccessibilityEvent is recycled after return)
        val texts = ArrayList<String>(4)
        evt.text.forEach { cs ->
            cs?.toString()?.takeIf { it.isNotBlank() && it.length <= 160 }?.let { texts.add(it) }
        }
        evt.contentDescription?.toString()?.takeIf { it.isNotBlank() && it.length <= 160 }?.let { texts.add(it) }

        val viewIds = ArrayList<String>(2)
        evt.className?.toString()?.takeIf { it.isNotBlank() }?.let { viewIds.add(it) }

        inspectionChannel.trySend(EventPayload(evtPkg, texts, viewIds, evtType))
    }

    private fun startInspectionWorker() {
        workerJob?.cancel()
        workerJob = serviceScope.launch {
            for (payload in inspectionChannel) {
                runCatching {
                    inspectAndEnforce(payload)
                }
                lastInspectionCompletedMs = System.currentTimeMillis()
            }
        }
    }

    private fun startActiveWindowWatchdog() {
        watchdogJob?.cancel()
        watchdogJob = serviceScope.launch {
            while (isActive) {
                delay(1500L)
                val pm = getSystemService(PowerManager::class.java)
                if (pm != null && !pm.isInteractive) continue

                val now = System.currentTimeMillis()
                // Skip watchdog poll if an accessibility event was already inspected very recently
                if ((now - lastInspectionCompletedMs) < 1100L) continue

                val app = SelfGuardApplication.instance
                val snapshot = app.repository.snapshot.value
                if (!hasAnyActiveRules(snapshot, now)) continue

                // Skip polling when AmarGuard itself is in foreground
                val activePkg = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
                if (activePkg == packageName) continue

                inspectionChannel.trySend(null)
            }
        }
    }

    private fun hasAnyActiveRules(snapshot: GuardRuntimeSnapshot, now: Long): Boolean {
        return snapshot.settings.shieldEnabled ||
            snapshot.settings.lockdownUntilMs > now ||
            snapshot.pendingChanges.isNotEmpty() ||
            GuardDecisionEngine.isCalmModeActive(snapshot.settings, now) ||
            GuardDecisionEngine.isMasterLockActive(snapshot.settings, now) ||
            GuardDecisionEngine.isWithinFocusSchedule(
                snapshot.settings,
                GuardDecisionEngine.currentMinuteOfDay(now)
            ) ||
            snapshot.lockedApps.values.any { GuardDecisionEngine.isAppActivelyLocked(it, now) }
    }

    private fun needsNodeTreeInspection(pkg: String, snapshot: GuardRuntimeSnapshot): Boolean {
        if (pkg == packageName) return false
        val s = snapshot.settings
        if (s.antiSettingsView && pkg in GuardDecisionEngine.SETTINGS_PACKAGES) return true
        if (s.antiPowerRestart && (pkg in GuardDecisionEngine.POWER_MENU_PACKAGES || pkg.contains("globalactions", ignoreCase = true))) return true
        if (pkg in GuardDecisionEngine.BROWSER_PACKAGES && snapshot.webRules.any { it.isEnabled }) return true
        if (s.blockYoutubeShorts && pkg in GuardDecisionEngine.YOUTUBE_PACKAGES) return true
        if (s.blockFacebookReels && pkg in GuardDecisionEngine.FACEBOOK_PACKAGES) return true
        if (s.blockInstagramReels && pkg in GuardDecisionEngine.INSTAGRAM_PACKAGES) return true
        if (s.blockSnapchatSpotlight && pkg in GuardDecisionEngine.SNAPCHAT_PACKAGES) return true
        return false
    }

    private fun isBatteryGrantFlowAllowed(now: Long): Boolean {
        if ((now - lastBatteryCheckMs) > 10_000L) {
            cachedBatteryIgnored = GuardPermissionHelper.isBatteryOptimizationIgnored(this)
            lastBatteryCheckMs = now
        }
        return !cachedBatteryIgnored
    }

    private fun inspectAndEnforce(
        payload: EventPayload?,
        snapshotOverride: GuardRuntimeSnapshot? = null
    ) {
        val app = SelfGuardApplication.instance
        val snapshot = snapshotOverride ?: app.repository.snapshot.value
        val now = System.currentTimeMillis()

        if (now - lastServiceCheckMs > 30_000L) {
            lastServiceCheckMs = now
            GuardForegroundService.ensureRunning(this)
        }

        if (snapshot.settings.lockdownUntilMs in 1..now) {
            serviceScope.launch(Dispatchers.IO) { app.repository.clearExpiredLockdownIfNeeded() }
            app.overlayManager.forceClearAll()
        }

        if (snapshot.settings.calmModeActive && snapshot.settings.calmModeUntilMs in 1..now) {
            serviceScope.launch(Dispatchers.IO) { app.repository.clearExpiredCalmModeIfNeeded() }
        }

        if (!hasAnyActiveRules(snapshot, now)) return

        val candidates = collectWindowCandidates(payload, snapshot)
        if (candidates.isEmpty()) return

        val allowBatteryGrant = isBatteryGrantFlowAllowed(now)
        for ((pkg, texts, viewIds) in candidates) {
            if (pkg == packageName) continue
            val decision = GuardDecisionEngine.evaluateWindowState(
                foregroundPackage = pkg,
                selfPackageName = packageName,
                visibleTexts = texts,
                visibleViewIds = viewIds,
                settings = snapshot.settings,
                lockedApps = snapshot.lockedApps,
                webRules = snapshot.webRules,
                nowMs = now,
                hasPendingCooldowns = snapshot.pendingChanges.isNotEmpty(),
                calmSafeSystemPackages = app.repository.calmSafeSystemPackages,
                allowBatteryGrantFlow = allowBatteryGrant
            )
            if (decision !is GuardDecision.Allow) {
                enforceDecision(decision, pkg, snapshot)
                return
            }
        }
    }

    private fun enforceDecision(
        decision: GuardDecision,
        foregroundPackage: String,
        snapshot: GuardRuntimeSnapshot
    ) {
        val app = SelfGuardApplication.instance
        val currentSettings = snapshot.settings

        when (decision) {
            GuardDecision.Allow -> Unit

            is GuardDecision.DeviceLockdownActive -> {
                GuardPermissionHelper.lockDeviceNow(this)
                performGlobalAction(GLOBAL_ACTION_HOME)
                app.overlayManager.showLockdownOverlay(decision.lockdownUntilMs)
            }

            is GuardDecision.BlockPowerMenu -> {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
                }
                performGlobalAction(GLOBAL_ACTION_BACK)
                performGlobalAction(GLOBAL_ACTION_HOME)
                launchHomeFallback()
                app.overlayManager.showBlockOverlay(
                    title = "Restart / Power Shield Active",
                    subtitle = "Power off and restart menu is blocked by AmarGuard protection.",
                    lockedUntilMs = currentSettings.masterLockUntilMs,
                    warningCount = currentSettings.warningCount,
                    warningThreshold = currentSettings.warningThreshold
                )
                recordWarningAsync(
                    eventType = GuardEventType.POWER_MENU_BLOCKED,
                    title = "Power / Restart Blocked",
                    detail = decision.detail,
                    packageName = foregroundPackage
                )
            }

            is GuardDecision.BlockSettingsTamper -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                performGlobalAction(GLOBAL_ACTION_HOME)
                launchHomeFallback()
                app.overlayManager.showBlockOverlay(
                    title = "Anti-Tamper Shield",
                    subtitle = "Viewing or modifying AmarGuard in System Settings is locked.",
                    lockedUntilMs = currentSettings.masterLockUntilMs,
                    warningCount = currentSettings.warningCount,
                    warningThreshold = currentSettings.warningThreshold
                )
                recordWarningAsync(
                    eventType = GuardEventType.SETTINGS_TAMPER_BLOCKED,
                    title = "Settings Tamper Blocked",
                    detail = decision.detail,
                    packageName = foregroundPackage
                )
            }

            is GuardDecision.BlockApp -> {
                performGlobalAction(GLOBAL_ACTION_HOME)
                launchHomeFallback()
                app.overlayManager.showBlockOverlay(
                    title = "${decision.appName} is Locked",
                    subtitle = "Stay committed. You cannot open this app until your lock timer expires.",
                    lockedUntilMs = decision.lockedUntilMs,
                    warningCount = currentSettings.warningCount,
                    warningThreshold = currentSettings.warningThreshold
                )
                recordWarningAsync(
                    eventType = GuardEventType.APP_BLOCKED,
                    title = "${decision.appName} Blocked",
                    detail = decision.reason,
                    packageName = decision.packageName
                )
            }

            is GuardDecision.BlockShortForm -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                val eventType = if (decision.platform.contains("Shorts")) {
                    GuardEventType.SHORTS_BLOCKED
                } else {
                    GuardEventType.REELS_BLOCKED
                }
                app.overlayManager.showBlockOverlay(
                    title = "${decision.platform} Blocked",
                    subtitle = "Short-form distraction feed closed to protect your focus.",
                    lockedUntilMs = currentSettings.shortsLockUntilMs,
                    warningCount = currentSettings.warningCount,
                    warningThreshold = currentSettings.warningThreshold
                )
                recordWarningAsync(
                    eventType = eventType,
                    title = "${decision.platform} Blocked",
                    detail = "Short-form feed closed automatically.",
                    packageName = decision.packageName
                )
            }

            is GuardDecision.BlockWebsiteInBrowser -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                performGlobalAction(GLOBAL_ACTION_HOME)
                app.overlayManager.showBlockOverlay(
                    title = "Website Blocked",
                    subtitle = "Access to \"${decision.matchedPattern}\" is blocked by AmarGuard.",
                    lockedUntilMs = currentSettings.masterLockUntilMs,
                    warningCount = currentSettings.warningCount,
                    warningThreshold = currentSettings.warningThreshold
                )
                recordWarningAsync(
                    eventType = GuardEventType.WEB_BLOCKED,
                    title = "Blocked Website",
                    detail = "Matched blocked rule: ${decision.matchedPattern}",
                    packageName = decision.browserPackage
                )
            }
        }
    }

    private fun recordWarningAsync(
        eventType: GuardEventType,
        title: String,
        detail: String,
        packageName: String
    ) {
        val app = SelfGuardApplication.instance
        serviceScope.launch(Dispatchers.IO) {
            val triggered = app.repository.recordInfractionAndCheckLockdown(
                eventType = eventType,
                title = title,
                detail = detail,
                packageName = packageName
            )
            val updated = app.repository.snapshot.value.settings
            if (triggered) {
                GuardPermissionHelper.lockDeviceNow(this@GuardAccessibilityService)
                app.overlayManager.showLockdownOverlay(updated.lockdownUntilMs)
            } else {
                app.overlayManager.updateWarningDisplay(updated.warningCount, updated.warningThreshold)
            }
        }
    }

    private fun launchHomeFallback() {
        runCatching {
            val home = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            }
            startActivity(home)
        }
    }

    private data class WindowCandidate(
        val packageName: String,
        val texts: List<String>,
        val viewIds: List<String>
    )

    private fun collectWindowCandidates(
        payload: EventPayload?,
        snapshot: GuardRuntimeSnapshot
    ): List<WindowCandidate> {
        val seenPackages = LinkedHashSet<String>()
        val results = ArrayList<WindowCandidate>(4)

        val rootNode = runCatching { rootInActiveWindow }.getOrNull()
        val evtPkg = payload?.packageName
        val rootPkg = rootNode?.packageName?.toString()?.takeIf { it.isNotBlank() }

        if (rootPkg != null && rootPkg != packageName && seenPackages.add(rootPkg)) {
            val shouldScrape = needsNodeTreeInspection(rootPkg, snapshot)
            val (texts, viewIds) = if (shouldScrape) {
                collectNodeSignals(rootNode, if (evtPkg == rootPkg) payload else null)
            } else {
                (if (evtPkg == rootPkg) payload?.texts.orEmpty() else emptyList()) to
                    (if (evtPkg == rootPkg) payload?.viewIds.orEmpty() else emptyList())
            }
            results.add(WindowCandidate(rootPkg, texts, viewIds))
        }

        if (evtPkg != null && evtPkg != packageName && seenPackages.add(evtPkg)) {
            results.add(
                WindowCandidate(
                    packageName = evtPkg,
                    texts = payload.texts,
                    viewIds = payload.viewIds
                )
            )
        }

        // Only inspect secondary/split-screen/floating windows on window state changes or watchdog polls (not every content scroll)
        val shouldInspectAllWindows = payload == null ||
            payload.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (shouldInspectAllWindows) {
            val windowList = runCatching { windows }.getOrNull().orEmpty()
            for (win in windowList) {
                val winRoot = runCatching { win.root }.getOrNull() ?: continue
                val winPkg = winRoot.packageName?.toString()?.takeIf { it.isNotBlank() } ?: continue
                if (winPkg == packageName) continue
                if (seenPackages.add(winPkg)) {
                    val (texts, viewIds) = if (needsNodeTreeInspection(winPkg, snapshot)) {
                        collectNodeSignals(winRoot, null)
                    } else {
                        emptyList<String>() to emptyList()
                    }
                    results.add(WindowCandidate(winPkg, texts, viewIds))
                }
            }
        }

        return results
    }

    private fun collectNodeSignals(
        root: AccessibilityNodeInfo?,
        payload: EventPayload?
    ): Pair<List<String>, List<String>> {
        val texts = ArrayList<String>(24)
        val viewIds = ArrayList<String>(20)

        if (payload != null) {
            texts.addAll(payload.texts)
            viewIds.addAll(payload.viewIds)
        }

        if (root == null) return texts to viewIds

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0

        while (queue.isNotEmpty() && visited < 60) {
            val node = queue.removeFirst()
            visited++
            node.text?.toString()?.takeIf { it.isNotBlank() && it.length <= 160 }?.let { texts.add(it) }
            node.contentDescription?.toString()?.takeIf { it.isNotBlank() && it.length <= 160 }?.let { texts.add(it) }
            node.viewIdResourceName?.takeIf { it.isNotBlank() }?.let { viewIds.add(it) }
            val childCount = minOf(node.childCount, 10)
            for (i in 0 until childCount) {
                runCatching { node.getChild(i) }.getOrNull()?.let { queue.add(it) }
            }
        }
        return texts to viewIds
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        watchdogJob?.cancel()
        workerJob?.cancel()
        inspectionChannel.close()
        serviceScope.cancel()
        super.onDestroy()
    }
}
