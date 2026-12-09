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
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class GuardAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var watchdogJob: Job? = null
    private var lastServiceCheckMs = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        GuardForegroundService.ensureRunning(this)
        startActiveWindowWatchdog()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val evt = event ?: return
        inspectAndEnforce(evt)
    }

    private fun startActiveWindowWatchdog() {
        watchdogJob?.cancel()
        watchdogJob = serviceScope.launch {
            while (isActive) {
                delay(500L)
                val pm = getSystemService(PowerManager::class.java)
                if (pm != null && !pm.isInteractive) continue

                val app = SelfGuardApplication.instance
                val snapshot = app.repository.snapshot.value
                val now = System.currentTimeMillis()
                val hasActiveRules = snapshot.settings.shieldEnabled ||
                    snapshot.settings.lockdownUntilMs > now ||
                    snapshot.pendingChanges.isNotEmpty() ||
                    GuardDecisionEngine.isCalmModeActive(snapshot.settings, now) ||
                    GuardDecisionEngine.isMasterLockActive(snapshot.settings, now) ||
                    GuardDecisionEngine.isWithinFocusSchedule(
                        snapshot.settings,
                        GuardDecisionEngine.currentMinuteOfDay(now)
                    ) ||
                    snapshot.lockedApps.values.any { GuardDecisionEngine.isAppActivelyLocked(it, now) }

                if (hasActiveRules) {
                    inspectAndEnforce(event = null, snapshotOverride = snapshot)
                }
            }
        }
    }

    private fun inspectAndEnforce(
        event: AccessibilityEvent?,
        snapshotOverride: GuardRuntimeSnapshot? = null
    ) {
        val app = SelfGuardApplication.instance
        val snapshot = snapshotOverride ?: app.repository.snapshot.value
        val now = System.currentTimeMillis()

        if (now - lastServiceCheckMs > 15_000L) {
            lastServiceCheckMs = now
            GuardForegroundService.ensureRunning(this)
        }

        if (snapshot.settings.lockdownUntilMs in 1..now) {
            serviceScope.launch { app.repository.clearExpiredLockdownIfNeeded() }
            app.overlayManager.forceClearAll()
        }

        if (snapshot.settings.calmModeActive && snapshot.settings.calmModeUntilMs in 1..now) {
            serviceScope.launch { app.repository.clearExpiredCalmModeIfNeeded() }
        }

        val candidates = collectWindowCandidates(event)
        if (candidates.isEmpty()) return

        val allowBatteryGrant = !GuardPermissionHelper.isBatteryOptimizationIgnored(this)
        for ((pkg, texts, viewIds) in candidates) {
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
        serviceScope.launch {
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

    private fun collectWindowCandidates(event: AccessibilityEvent?): List<WindowCandidate> {
        val seenPackages = LinkedHashSet<String>()
        val results = ArrayList<WindowCandidate>(4)

        val rootNode = runCatching { rootInActiveWindow }.getOrNull()
        val evtPkg = event?.packageName?.toString()?.takeIf { it.isNotBlank() }
        val rootPkg = rootNode?.packageName?.toString()?.takeIf { it.isNotBlank() }

        if (rootPkg != null && seenPackages.add(rootPkg)) {
            val (texts, viewIds) = collectNodeSignals(rootNode, event)
            results.add(WindowCandidate(rootPkg, texts, viewIds))
        }

        if (evtPkg != null && seenPackages.add(evtPkg)) {
            val matchingRoot = if (rootPkg == evtPkg) rootNode else null
            val (texts, viewIds) = collectNodeSignals(matchingRoot, event)
            results.add(WindowCandidate(evtPkg, texts, viewIds))
        }

        // Also inspect all interactive windows (split-screen, floating windows, PiP)
        val windowList = runCatching { windows }.getOrNull().orEmpty()
        for (win in windowList) {
            val winRoot = runCatching { win.root }.getOrNull() ?: continue
            val winPkg = winRoot.packageName?.toString()?.takeIf { it.isNotBlank() } ?: continue
            if (seenPackages.add(winPkg)) {
                val (texts, viewIds) = collectNodeSignals(winRoot, null)
                results.add(WindowCandidate(winPkg, texts, viewIds))
            }
        }

        return results
    }

    private fun collectNodeSignals(
        root: AccessibilityNodeInfo?,
        event: AccessibilityEvent?
    ): Pair<List<String>, List<String>> {
        val texts = ArrayList<String>(28)
        val viewIds = ArrayList<String>(24)

        if (event != null) {
            event.text.forEach { cs ->
                cs?.toString()?.takeIf { it.isNotBlank() && it.length <= 160 }?.let { texts.add(it) }
            }
            event.contentDescription?.toString()?.takeIf { it.isNotBlank() && it.length <= 160 }?.let { texts.add(it) }
            event.className?.toString()?.takeIf { it.isNotBlank() }?.let { viewIds.add(it) }
        }

        if (root == null) return texts to viewIds

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0

        while (queue.isNotEmpty() && visited < 85) {
            val node = queue.removeFirst()
            visited++
            node.text?.toString()?.takeIf { it.isNotBlank() && it.length <= 160 }?.let { texts.add(it) }
            node.contentDescription?.toString()?.takeIf { it.isNotBlank() && it.length <= 160 }?.let { texts.add(it) }
            node.viewIdResourceName?.takeIf { it.isNotBlank() }?.let { viewIds.add(it) }
            val childCount = minOf(node.childCount, 12)
            for (i in 0 until childCount) {
                runCatching { node.getChild(i) }.getOrNull()?.let { queue.add(it) }
            }
        }
        return texts to viewIds
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        watchdogJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }
}
