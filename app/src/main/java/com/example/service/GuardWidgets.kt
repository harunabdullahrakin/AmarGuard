package com.example.service

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.SelfGuardApplication
import com.example.data.GuardDecisionEngine

object GuardWidgetUpdater {

    const val EXTRA_OPEN_TAB = "extra_open_tab"
    const val TAB_CALM = "calm"

    fun updateAllWidgets(context: Context) {
        val appContext = context.applicationContext
        val mgr = AppWidgetManager.getInstance(appContext) ?: return

        val shieldIds = mgr.getAppWidgetIds(ComponentName(appContext, GuardStreakWidgetProvider::class.java))
        if (shieldIds.isNotEmpty()) {
            updateShieldWidgets(appContext, mgr, shieldIds)
        }

        val calmIds = mgr.getAppWidgetIds(ComponentName(appContext, CalmModeWidgetProvider::class.java))
        if (calmIds.isNotEmpty()) {
            updateCalmWidgets(appContext, mgr, calmIds)
        }
    }

    fun requestPinShieldWidget(context: Context): Boolean {
        return requestPin(context, GuardStreakWidgetProvider::class.java)
    }

    fun requestPinCalmWidget(context: Context): Boolean {
        return requestPin(context, CalmModeWidgetProvider::class.java)
    }

    private fun requestPin(context: Context, providerClass: Class<out AppWidgetProvider>): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val mgr = AppWidgetManager.getInstance(context) ?: return false
        if (!mgr.isRequestPinAppWidgetSupported) return false
        return runCatching {
            mgr.requestPinAppWidget(ComponentName(context, providerClass), null, null)
        }.getOrDefault(false)
    }

    internal fun updateShieldWidgets(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val snapshot = runCatching { SelfGuardApplication.instance.repository.snapshot.value }.getOrNull()
        val settings = snapshot?.settings
        val now = System.currentTimeMillis()
        val isOn = settings?.shieldEnabled ?: true
        val streakText = if (settings != null && settings.streakStartMs > 0L) {
            GuardDecisionEngine.formatStreakDuration(settings.streakStartMs, now)
        } else {
            "0d 0h"
        }
        val bestDays = maxOf(
            settings?.bestStreakDays ?: 0,
            GuardDecisionEngine.computeStreakDays(settings?.streakStartMs ?: 0L, now)
        )
        val lockedCount = snapshot?.lockedApps?.values?.count {
            GuardDecisionEngine.isAppActivelyLocked(it, now)
        } ?: 0
        val totalBlocks = settings?.totalBlocksCount ?: 0

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            401,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        appWidgetIds.forEach { widgetId ->
            val views = RemoteViews(context.packageName, R.layout.widget_shield_streak).apply {
                setTextViewText(R.id.widget_status_badge, if (isOn) "ON" else "OFF")
                setInt(
                    R.id.widget_status_badge,
                    "setBackgroundResource",
                    if (isOn) R.drawable.widget_pill_active else R.drawable.widget_pill_off
                )
                setTextColor(
                    R.id.widget_status_badge,
                    Color.parseColor(if (isOn) "#FFD8BD" else "#FCA5A5")
                )
                setTextViewText(R.id.widget_streak_value, streakText)
                setTextViewText(R.id.widget_locked_count, "$lockedCount apps locked")
                setTextViewText(R.id.widget_blocks_count, "$totalBlocks blocks • Best ${bestDays}d")
                setOnClickPendingIntent(R.id.widget_root, pendingIntent)
            }
            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }

    internal fun updateCalmWidgets(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val snapshot = runCatching { SelfGuardApplication.instance.repository.snapshot.value }.getOrNull()
        val settings = snapshot?.settings
        val now = System.currentTimeMillis()
        val calmActive = settings != null && GuardDecisionEngine.isCalmModeActive(settings, now)

        val openCalmIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TAB, TAB_CALM)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            402,
            openCalmIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        appWidgetIds.forEach { widgetId ->
            val views = RemoteViews(context.packageName, R.layout.widget_calm_mode).apply {
                if (calmActive) {
                    val left = GuardDecisionEngine.formatRemainingTime(settings.calmModeUntilMs, now)
                    setTextViewText(R.id.calm_widget_badge, "ACTIVE")
                    setTextViewText(R.id.calm_widget_subtext, "$left remaining")
                } else {
                    setTextViewText(R.id.calm_widget_badge, "READY")
                    setTextViewText(R.id.calm_widget_subtext, "Tap to enter Calm Mode")
                }
                setOnClickPendingIntent(R.id.calm_widget_root, pendingIntent)
            }
            appWidgetManager.updateAppWidget(widgetId, views)
        }
    }
}

class GuardStreakWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        GuardWidgetUpdater.updateShieldWidgets(context.applicationContext, appWidgetManager, appWidgetIds)
    }
}

class CalmModeWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        GuardWidgetUpdater.updateCalmWidgets(context.applicationContext, appWidgetManager, appWidgetIds)
    }
}
