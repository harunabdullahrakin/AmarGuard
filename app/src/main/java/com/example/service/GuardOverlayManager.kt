package com.example.service

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.example.SelfGuardApplication
import com.example.data.GuardDecisionEngine
import com.example.ui.LockShieldActivity

class GuardOverlayManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentOverlayView: View? = null
    private var countdownRunnable: Runnable? = null
    private var isLockdownMode: Boolean = false

    fun showBlockOverlay(
        title: String,
        subtitle: String,
        lockedUntilMs: Long,
        warningCount: Int,
        warningThreshold: Int,
        onGoHome: () -> Unit = {}
    ) {
        mainHandler.post {
            if (isLockdownMode && currentOverlayView != null) {
                return@post
            }
            if (!Settings.canDrawOverlays(context)) {
                launchFallbackActivity(title, subtitle, lockedUntilMs, isLockdown = false)
                return@post
            }
            removeCurrentViewInternal()
            isLockdownMode = false

            val container = createOverlayLayout(
                badgeText = "SELFGUARD OVERLAY ACTIVE",
                badgeColor = Color.parseColor("#00D492"),
                titleText = title,
                subtitleText = subtitle,
                warningSummary = "Warnings: $warningCount / $warningThreshold before auto phone lock",
                lockedUntilMs = lockedUntilMs,
                allowDismiss = true,
                onGoHome = {
                    dismiss()
                    onGoHome()
                    goHomeIntent()
                }
            )
            attachOverlayView(container)
        }
    }

    fun showLockdownOverlay(lockdownUntilMs: Long) {
        mainHandler.post {
            if (!Settings.canDrawOverlays(context)) {
                launchFallbackActivity(
                    title = "5-Minute Phone Lockdown",
                    subtitle = "Too many warnings triggered. Wait for the cooldown timer to finish.",
                    lockedUntilMs = lockdownUntilMs,
                    isLockdown = true
                )
                return@post
            }
            removeCurrentViewInternal()
            isLockdownMode = true

            val container = createOverlayLayout(
                badgeText = "PENALTY LOCKDOWN",
                badgeColor = Color.parseColor("#EF4444"),
                titleText = "Device Locked for Cooldown",
                subtitleText = "You reached your warning limit. Step away, breathe, and let the timer complete.",
                warningSummary = "Screen & app access restricted until cooldown ends",
                lockedUntilMs = lockdownUntilMs,
                allowDismiss = false,
                onGoHome = {}
            )
            attachOverlayView(container)
        }
    }

    fun dismiss() {
        mainHandler.post {
            if (!isLockdownMode) {
                removeCurrentViewInternal()
            }
        }
    }

    fun forceClearAll() {
        mainHandler.post {
            isLockdownMode = false
            removeCurrentViewInternal()
        }
    }

    private fun attachOverlayView(view: View) {
        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        runCatching {
            windowManager.addView(view, params)
            currentOverlayView = view
        }
    }

    private fun createOverlayLayout(
        badgeText: String,
        badgeColor: Int,
        titleText: String,
        subtitleText: String,
        warningSummary: String,
        lockedUntilMs: Long,
        allowDismiss: Boolean,
        onGoHome: () -> Unit
    ): View {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#F5090E17"))
            setPadding(dp(28), dp(48), dp(28), dp(48))
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(28), dp(24), dp(28))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#131C2B"))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), badgeColor)
            }
        }

        val badge = TextView(context).apply {
            text = badgeText
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(badgeColor)
            letterSpacing = 0.12f
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1A2639"))
                cornerRadius = dp(100).toFloat()
            }
        }

        val title = TextView(context).apply {
            text = titleText
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, dp(8))
        }

        val subtitle = TextView(context).apply {
            text = subtitleText
            textSize = 15f
            setTextColor(Color.parseColor("#B0BED3"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(20))
        }

        val timerView = TextView(context).apply {
            textSize = 30f
            typeface = Typeface.MONOSPACE
            setTextColor(badgeColor)
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(14), dp(20), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0B111B"))
                cornerRadius = dp(16).toFloat()
            }
        }

        val warningText = TextView(context).apply {
            text = warningSummary
            textSize = 13f
            setTextColor(Color.parseColor("#F59E0B"))
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(24))
        }

        card.addView(badge)
        card.addView(title)
        card.addView(subtitle)
        card.addView(timerView)
        card.addView(warningText)

        if (allowDismiss) {
            val homeBtn = Button(context).apply {
                text = "Return to Safe Home"
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#09101A"))
                setPadding(dp(24), dp(14), dp(24), dp(14))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#00D492"))
                    cornerRadius = dp(14).toFloat()
                }
                setOnClickListener { onGoHome() }
            }
            card.addView(homeBtn)
        }

        root.addView(
            card,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        startCountdownUpdater(timerView, lockedUntilMs, isLockdownMode)
        return root
    }

    private fun startCountdownUpdater(
        timerView: TextView,
        lockedUntilMs: Long,
        clearLockdownOnExpire: Boolean
    ) {
        countdownRunnable?.let { mainHandler.removeCallbacks(it) }
        val runnable = object : Runnable {
            override fun run() {
                val now = System.currentTimeMillis()
                if (lockedUntilMs > 0L && now >= lockedUntilMs) {
                    timerView.text = "00:00"
                    if (clearLockdownOnExpire) {
                        isLockdownMode = false
                        removeCurrentViewInternal()
                        SelfGuardApplication.instance.let { app ->
                            // Repository clears expired lockdown asynchronously on next check
                        }
                    }
                    return
                }
                timerView.text = if (lockedUntilMs <= 0L) {
                    "LOCKED"
                } else {
                    GuardDecisionEngine.formatRemainingTime(lockedUntilMs, now)
                }
                mainHandler.postDelayed(this, 1000L)
            }
        }
        countdownRunnable = runnable
        mainHandler.post(runnable)
    }

    private fun removeCurrentViewInternal() {
        countdownRunnable?.let { mainHandler.removeCallbacks(it) }
        countdownRunnable = null
        currentOverlayView?.let { view ->
            runCatching { windowManager.removeViewImmediate(view) }
            currentOverlayView = null
        }
    }

    private fun launchFallbackActivity(
        title: String,
        subtitle: String,
        lockedUntilMs: Long,
        isLockdown: Boolean
    ) {
        val intent = Intent(context, LockShieldActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(LockShieldActivity.EXTRA_TITLE, title)
            putExtra(LockShieldActivity.EXTRA_SUBTITLE, subtitle)
            putExtra(LockShieldActivity.EXTRA_UNTIL_MS, lockedUntilMs)
            putExtra(LockShieldActivity.EXTRA_IS_LOCKDOWN, isLockdown)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun goHomeIntent() {
        val home = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { context.startActivity(home) }
    }
}
