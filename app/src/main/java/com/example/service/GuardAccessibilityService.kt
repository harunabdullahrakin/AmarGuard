package com.example.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.SelfGuardApplication
import com.example.data.GuardDecision
import com.example.data.GuardDecisionEngine
import com.example.data.GuardEventType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class GuardAccessibilityService : AccessibilityService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onServiceConnected() {
        super.onServiceConnected()
        GuardForegroundService.ensureRunning(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val evt = event ?: return
        val pkg = evt.packageName?.toString()?.takeIf { it.isNotBlank() } ?: return
        val app = SelfGuardApplication.instance
        val snapshot = app.repository.snapshot.value
        val now = System.currentTimeMillis()

        // Clear expired lockdown automatically
        if (snapshot.settings.lockdownUntilMs in 1..now) {
            serviceScope.launch { app.repository.clearExpiredLockdownIfNeeded() }
            app.overlayManager.forceClearAll()
        }

        val (texts, viewIds) = collectNodeSignals(rootInActiveWindow, evt)
        val decision = GuardDecisionEngine.evaluateWindowState(
            foregroundPackage = pkg,
            selfPackageName = packageName,
            visibleTexts = texts,
            visibleViewIds = viewIds,
            settings = snapshot.settings,
            lockedApps = snapshot.lockedApps,
            webRules = snapshot.webRules,
            nowMs = now
        )

        when (decision) {
            GuardDecision.Allow -> Unit

            is GuardDecision.DeviceLockdownActive -> {
                GuardPermissionHelper.lockDeviceNow(this)
                performGlobalAction(GLOBAL_ACTION_HOME)
                app.overlayManager.showLockdownOverlay(decision.lockdownUntilMs)
            }

            is GuardDecision.BlockPowerMenu -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                performGlobalAction(GLOBAL_ACTION_HOME)
                serviceScope.launch {
                    val triggered = app.repository.recordInfractionAndCheckLockdown(
                        eventType = GuardEventType.POWER_MENU_BLOCKED,
                        title = "Power / Restart Blocked",
                        detail = decision.detail,
                        packageName = pkg
                    )
                    if (!triggered) {
                        val updated = app.repository.snapshot.value.settings
                        app.overlayManager.showBlockOverlay(
                            title = "Restart / Power Shield Active",
                            subtitle = "Power menu is locked while your SelfGuard commitment is active.",
                            lockedUntilMs = updated.masterLockUntilMs,
                            warningCount = updated.warningCount,
                            warningThreshold = updated.warningThreshold
                        )
                    }
                }
            }

            is GuardDecision.BlockSettingsTamper -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                performGlobalAction(GLOBAL_ACTION_HOME)
                serviceScope.launch {
                    val triggered = app.repository.recordInfractionAndCheckLockdown(
                        eventType = GuardEventType.SETTINGS_TAMPER_BLOCKED,
                        title = "Settings Tamper Blocked",
                        detail = decision.detail,
                        packageName = pkg
                    )
                    if (!triggered) {
                        val updated = app.repository.snapshot.value.settings
                        app.overlayManager.showBlockOverlay(
                            title = "Anti-Tamper Shield",
                            subtitle = "Viewing or modifying SelfGuard in System Settings is locked.",
                            lockedUntilMs = updated.masterLockUntilMs,
                            warningCount = updated.warningCount,
                            warningThreshold = updated.warningThreshold
                        )
                    }
                }
            }

            is GuardDecision.BlockApp -> {
                performGlobalAction(GLOBAL_ACTION_HOME)
                serviceScope.launch {
                    val triggered = app.repository.recordInfractionAndCheckLockdown(
                        eventType = GuardEventType.APP_BLOCKED,
                        title = "${decision.appName} Blocked",
                        detail = decision.reason,
                        packageName = decision.packageName
                    )
                    if (!triggered) {
                        val updated = app.repository.snapshot.value.settings
                        app.overlayManager.showBlockOverlay(
                            title = "${decision.appName} is Locked",
                            subtitle = "Stay committed. You cannot open this app until your lock timer expires.",
                            lockedUntilMs = decision.lockedUntilMs,
                            warningCount = updated.warningCount,
                            warningThreshold = updated.warningThreshold
                        )
                    }
                }
            }

            is GuardDecision.BlockShortForm -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                serviceScope.launch {
                    val eventType = if (decision.platform.contains("Shorts")) {
                        GuardEventType.SHORTS_BLOCKED
                    } else {
                        GuardEventType.REELS_BLOCKED
                    }
                    val triggered = app.repository.recordInfractionAndCheckLockdown(
                        eventType = eventType,
                        title = "${decision.platform} Blocked",
                        detail = "Short-form feed closed automatically.",
                        packageName = decision.packageName
                    )
                    if (!triggered) {
                        val updated = app.repository.snapshot.value.settings
                        app.overlayManager.showBlockOverlay(
                            title = "${decision.platform} Blocked",
                            subtitle = "Short-form distraction feed closed to protect your focus.",
                            lockedUntilMs = updated.shortsLockUntilMs,
                            warningCount = updated.warningCount,
                            warningThreshold = updated.warningThreshold
                        )
                    }
                }
            }

            is GuardDecision.BlockWebsiteInBrowser -> {
                performGlobalAction(GLOBAL_ACTION_BACK)
                performGlobalAction(GLOBAL_ACTION_HOME)
                serviceScope.launch {
                    val triggered = app.repository.recordInfractionAndCheckLockdown(
                        eventType = GuardEventType.WEB_BLOCKED,
                        title = "Blocked Website",
                        detail = "Matched blocked rule: ${decision.matchedPattern}",
                        packageName = decision.browserPackage
                    )
                    if (!triggered) {
                        val updated = app.repository.snapshot.value.settings
                        app.overlayManager.showBlockOverlay(
                            title = "Website Blocked",
                            subtitle = "Access to \"${decision.matchedPattern}\" is blocked by SelfGuard.",
                            lockedUntilMs = updated.masterLockUntilMs,
                            warningCount = updated.warningCount,
                            warningThreshold = updated.warningThreshold
                        )
                    }
                }
            }
        }
    }

    private fun collectNodeSignals(
        root: AccessibilityNodeInfo?,
        event: AccessibilityEvent
    ): Pair<List<String>, List<String>> {
        val texts = ArrayList<String>(28)
        val viewIds = ArrayList<String>(24)

        event.text.forEach { cs ->
            cs?.toString()?.takeIf { it.isNotBlank() && it.length <= 160 }?.let { texts.add(it) }
        }
        event.contentDescription?.toString()?.takeIf { it.isNotBlank() && it.length <= 160 }?.let { texts.add(it) }
        event.className?.toString()?.takeIf { it.isNotBlank() }?.let { viewIds.add(it) }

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
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return texts to viewIds
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
    }
}
