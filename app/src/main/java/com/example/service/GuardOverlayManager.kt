package com.example.service

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.R
import com.example.data.GuardDecisionEngine
import com.example.ui.LockShieldActivity

class GuardOverlayManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentOverlayView: View? = null
    private var currentOverlayKey: String? = null
    private var currentWarningView: TextView? = null
    private val activeBlurViews = ArrayList<View>()
    private var countdownRunnable: Runnable? = null
    private var isLockdownMode: Boolean = false

    val isBlockOverlayShowing: Boolean
        get() = currentOverlayView != null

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

            val warningSummary = "Warnings: $warningCount / $warningThreshold before auto phone lock"
            if (!isLockdownMode && currentOverlayView != null && currentOverlayKey == title) {
                currentWarningView?.text = warningSummary
                return@post
            }

            clearBlurPatchesInternal()
            removeCurrentViewInternal()
            isLockdownMode = false
            currentOverlayKey = title

            val container = createOverlayLayout(
                badgeText = "AMARGUARD OVERLAY ACTIVE",
                badgeColor = Color.parseColor("#FF964F"),
                titleText = title,
                subtitleText = subtitle,
                warningSummary = warningSummary,
                lockedUntilMs = lockedUntilMs,
                allowDismiss = true,
                onGoHome = {
                    onGoHome()
                    goHomeIntent()
                    mainHandler.postDelayed({ dismiss() }, 180L)
                }
            )
            attachOverlayView(container, title, subtitle, lockedUntilMs, isLockdown = false)
        }
    }

    fun showLockdownOverlay(lockdownUntilMs: Long) {
        mainHandler.post {
            val title = "Device Locked for Cooldown"
            val subtitle = "Warning limit reached. Wait until the cooldown timer completes."
            if (!Settings.canDrawOverlays(context)) {
                launchFallbackActivity(
                    title = title,
                    subtitle = subtitle,
                    lockedUntilMs = lockdownUntilMs,
                    isLockdown = true
                )
                return@post
            }
            if (isLockdownMode && currentOverlayView != null) {
                return@post
            }
            clearBlurPatchesInternal()
            removeCurrentViewInternal()
            isLockdownMode = true
            currentOverlayKey = "LOCKDOWN"

            val hasParentEmail = runCatching {
                com.example.SelfGuardApplication.instance.repository.snapshot.value.settings.hasParentEmergencyEmail
            }.getOrDefault(false)

            val container = createOverlayLayout(
                badgeText = "PENALTY LOCKDOWN",
                badgeColor = Color.parseColor("#EF4444"),
                titleText = title,
                subtitleText = subtitle,
                warningSummary = "Screen & app access restricted until cooldown ends",
                lockedUntilMs = lockdownUntilMs,
                allowDismiss = false,
                onGoHome = {},
                onEmergencyUnlock = if (hasParentEmail) {
                    {
                        isLockdownMode = false
                        removeCurrentViewInternal()
                        launchFallbackActivity(
                            title = title,
                            subtitle = subtitle,
                            lockedUntilMs = lockdownUntilMs,
                            isLockdown = true
                        )
                    }
                } else null
            )
            attachOverlayView(container, title, subtitle, lockdownUntilMs, isLockdown = true)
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
            clearBlurPatchesInternal()
            removeCurrentViewInternal()
        }
    }

    fun showBlurPatches(rects: List<Rect>, badgeLabel: String = "BLURRED") {
        mainHandler.post {
            if (isLockdownMode || currentOverlayView != null || !Settings.canDrawOverlays(context)) {
                return@post
            }
            clearBlurPatchesInternal()
            if (rects.isEmpty()) return@post

            val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            }

            val density = context.resources.displayMetrics.density
            fun dp(v: Int): Int = (v * density).toInt()

            rects.forEach { rect ->
                if (rect.width() <= 24 || rect.height() <= 24) return@forEach
                val patchView = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        setColor(Color.parseColor("#EB1B130E"))
                        cornerRadius = dp(18).toFloat()
                        setStroke(dp(1), Color.parseColor("#FF964F"))
                    }
                    addView(
                        TextView(context).apply {
                            text = badgeLabel
                            textSize = 11f
                            typeface = Typeface.DEFAULT_BOLD
                            setTextColor(Color.parseColor("#FFD8BD"))
                            letterSpacing = 0.14f
                            gravity = Gravity.CENTER
                        }
                    )
                }

                var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                }

                val params = WindowManager.LayoutParams(
                    rect.width(),
                    rect.height(),
                    layoutType,
                    flags,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = rect.left
                    y = rect.top
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        blurBehindRadius = 60
                    }
                }

                runCatching {
                    windowManager.addView(patchView, params)
                    activeBlurViews.add(patchView)
                }
            }
        }
    }

    fun clearBlurPatches() {
        mainHandler.post {
            clearBlurPatchesInternal()
        }
    }

    private fun clearBlurPatchesInternal() {
        if (activeBlurViews.isEmpty()) return
        activeBlurViews.forEach { view ->
            runCatching { windowManager.removeViewImmediate(view) }
        }
        activeBlurViews.clear()
    }

    fun updateWarningDisplay(warningCount: Int, warningThreshold: Int) {
        mainHandler.post {
            if (!isLockdownMode && currentOverlayView != null) {
                currentWarningView?.text = "Warnings: $warningCount / $warningThreshold before auto phone lock"
            }
        }
    }

    private fun attachOverlayView(
        view: View,
        fallbackTitle: String,
        fallbackSubtitle: String,
        lockedUntilMs: Long,
        isLockdown: Boolean
    ) {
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
        }.onFailure {
            currentOverlayView = null
            currentOverlayKey = null
            currentWarningView = null
            launchFallbackActivity(fallbackTitle, fallbackSubtitle, lockedUntilMs, isLockdown)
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
        onGoHome: () -> Unit,
        onEmergencyUnlock: (() -> Unit)? = null
    ): View {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#F5130D0A"))
            setPadding(dp(28), dp(48), dp(28), dp(48))
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(28), dp(24), dp(28))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#251A14"))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), badgeColor)
            }
        }

        val logoView = ImageView(context).apply {
            setImageResource(R.drawable.ic_selfguard_app_icon)
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72)).apply {
                bottomMargin = dp(14)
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
                setColor(Color.parseColor("#382214"))
                cornerRadius = dp(100).toFloat()
            }
        }

        val title = TextView(context).apply {
            text = titleText
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#FFF1E7"))
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(8))
        }

        val subtitle = TextView(context).apply {
            text = subtitleText
            textSize = 15f
            setTextColor(Color.parseColor("#CBB19E"))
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
                setColor(Color.parseColor("#130D0A"))
                cornerRadius = dp(16).toFloat()
            }
        }

        val warningText = TextView(context).apply {
            text = warningSummary
            textSize = 13f
            setTextColor(Color.parseColor("#FFB86C"))
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(24))
        }
        currentWarningView = warningText

        card.addView(logoView)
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
                setTextColor(Color.parseColor("#381602"))
                setPadding(dp(24), dp(14), dp(24), dp(14))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#FF964F"))
                    cornerRadius = dp(14).toFloat()
                }
                setOnClickListener { onGoHome() }
            }
            card.addView(homeBtn)
        } else if (onEmergencyUnlock != null) {
            val emergencyBtn = Button(context).apply {
                text = "Parent Emergency Unlock"
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.parseColor("#FFE5D4"))
                setPadding(dp(20), dp(12), dp(20), dp(12))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#382214"))
                    cornerRadius = dp(14).toFloat()
                    setStroke(dp(1), Color.parseColor("#FF964F"))
                }
                setOnClickListener { onEmergencyUnlock() }
            }
            card.addView(emergencyBtn)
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
        currentOverlayKey = null
        currentWarningView = null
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
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }
        runCatching { context.startActivity(home) }
    }
}
