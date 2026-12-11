package com.example.service

import android.app.Activity
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.SelfGuardApplication
import com.example.data.GuardEventType
import com.example.data.VisualContentAnalyzer
import com.example.data.VisualExposureLevel
import com.example.data.VisualShieldActionMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class VisualGuardService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var scanJob: Job? = null
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var reusableBitmap: Bitmap? = null
    private var screenWidthPx: Int = 1080
    private var screenHeightPx: Int = 1920
    private var captureWidth: Int = 240
    private var captureHeight: Int = 426
    private var lastBlurNoticeMs: Long = 0L

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            cleanupProjection()
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            cleanupProjection()
            stopSelf()
            return START_NOT_STICKY
        }

        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        } else {
            0
        }
        val foregroundStarted = runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildStatusNotification(),
                serviceType
            )
        }.isSuccess
        if (!foregroundStarted) {
            cleanupProjection()
            stopSelf()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            cleanupProjection()
            stopSelf()
            return START_NOT_STICKY
        }

        val started = startProjection(resultCode, resultData)
        if (!started) {
            cleanupProjection()
            stopSelf()
            return START_NOT_STICKY
        }

        _isRunning.value = true
        startScanLoop()
        return START_NOT_STICKY
    }

    private fun startProjection(resultCode: Int, data: Intent): Boolean {
        cleanupProjection()
        val mgr = getSystemService(MediaProjectionManager::class.java) ?: return false
        val projection = runCatching { mgr.getMediaProjection(resultCode, data) }.getOrNull() ?: return false
        mediaProjection = projection
        projection.registerCallback(projectionCallback, null)

        val wm = getSystemService(WindowManager::class.java)
        val (fullW, fullH) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            val bounds = wm.currentWindowMetrics.bounds
            bounds.width().coerceAtLeast(320) to bounds.height().coerceAtLeast(320)
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels.coerceAtLeast(320) to dm.heightPixels.coerceAtLeast(320)
        }
        screenWidthPx = fullW
        screenHeightPx = fullH
        captureWidth = 240
        captureHeight = ((fullH.toFloat() / fullW.toFloat()) * captureWidth).toInt().coerceIn(240, 640)
        val densityDpi = resources.displayMetrics.densityDpi

        val reader = ImageReader.newInstance(captureWidth, captureHeight, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        virtualDisplay = runCatching {
            projection.createVirtualDisplay(
                "SelfGuardVisualScanner",
                captureWidth,
                captureHeight,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                null
            )
        }.getOrNull()

        return virtualDisplay != null
    }

    private fun startScanLoop() {
        scanJob?.cancel()
        scanJob = serviceScope.launch {
            val app = SelfGuardApplication.instance
            val powerManager = getSystemService(PowerManager::class.java)
            while (isActive && _isRunning.value) {
                val settings = app.repository.snapshot.value.settings
                val intervalMs = settings.visualScanIntervalMs.coerceIn(700L, 4000L)

                if (!settings.visualShieldEnabled) {
                    app.overlayManager.clearBlurPatches()
                    cleanupProjection()
                    stopSelf()
                    break
                }

                val isScreenOn = powerManager?.isInteractive ?: true
                if (!isScreenOn || app.overlayManager.isBlockOverlayShowing) {
                    app.overlayManager.clearBlurPatches()
                    delay(intervalMs)
                    continue
                }

                if ((!settings.blockNudeContent && !settings.blockSemiNudeContent) ||
                    !com.example.data.GuardDecisionEngine.isBlockingActiveNow(settings)
                ) {
                    app.overlayManager.clearBlurPatches()
                    delay(intervalMs)
                    continue
                }

                analyzeLatestFrame(
                    app = app,
                    sensitivity = settings.visualSensitivity,
                    mode = settings.visualShieldMode,
                    blockNude = settings.blockNudeContent,
                    blockSemiNude = settings.blockSemiNudeContent
                )
                delay(intervalMs)
            }
        }
    }

    private suspend fun analyzeLatestFrame(
        app: SelfGuardApplication,
        sensitivity: com.example.data.VisualSensitivity,
        mode: VisualShieldActionMode,
        blockNude: Boolean,
        blockSemiNude: Boolean
    ) {
        val reader = imageReader ?: return
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        val result = try {
            val plane = image.planes.firstOrNull() ?: return
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val rowPadding = (rowStride - pixelStride * captureWidth).coerceAtLeast(0)
            val bitmapWidth = captureWidth + rowPadding / pixelStride
            val bmp = reusableBitmap?.takeIf { it.width == bitmapWidth && it.height == captureHeight }
                ?: Bitmap.createBitmap(bitmapWidth, captureHeight, Bitmap.Config.ARGB_8888).also {
                    reusableBitmap?.recycle()
                    reusableBitmap = it
                }
            val buffer = plane.buffer
            buffer.rewind()
            bmp.copyPixelsFromBuffer(buffer)

            val cropped = if (bitmapWidth == captureWidth) {
                bmp
            } else {
                Bitmap.createBitmap(bmp, 0, 0, captureWidth, captureHeight)
            }
            try {
                VisualContentAnalyzer.analyzeBitmap(cropped, sensitivity)
            } finally {
                if (cropped !== bmp) cropped.recycle()
            }
        } finally {
            runCatching { image.close() }
        }

        val shouldHandle = when (result.level) {
            VisualExposureLevel.NONE -> false
            VisualExposureLevel.NUDE -> blockNude
            VisualExposureLevel.SEMI_NUDE -> blockSemiNude
        }
        if (!shouldHandle) {
            app.overlayManager.clearBlurPatches()
            return
        }

        val rects = result.regions.map { it.toScreenRect(screenWidthPx, screenHeightPx) }
        val shouldFullBlock = when (mode) {
            VisualShieldActionMode.BLUR_ONLY -> false
            VisualShieldActionMode.BLUR_AND_BLOCK -> result.level == VisualExposureLevel.NUDE
            VisualShieldActionMode.BLOCK_ALL -> true
        }

        if (shouldFullBlock) {
            app.overlayManager.clearBlurPatches()
            val levelLabel = if (result.level == VisualExposureLevel.NUDE) "Explicit" else "Semi-Nude"
            val triggered = app.repository.recordInfractionAndCheckLockdown(
                eventType = GuardEventType.VISUAL_CONTENT_DETECTED,
                title = "$levelLabel Content Blocked",
                detail = "Visual Shield blocked ${levelLabel.lowercase()} screen content.",
                countsAsWarning = true
            )
            if (triggered) {
                val updated = app.repository.snapshot.value.settings
                GuardPermissionHelper.lockDeviceNow(this)
                app.overlayManager.showLockdownOverlay(updated.lockdownUntilMs)
            } else {
                val updated = app.repository.snapshot.value.settings
                val home = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                }
                runCatching { startActivity(home) }
                app.overlayManager.showBlockOverlay(
                    title = "Visual Shield Blocked",
                    subtitle = "$levelLabel screen content detected and closed.",
                    lockedUntilMs = updated.masterLockUntilMs,
                    warningCount = updated.warningCount,
                    warningThreshold = updated.warningThreshold
                )
            }
        } else {
            val badge = if (result.level == VisualExposureLevel.NUDE) "BLOCKED REGION" else "BLURRED"
            app.overlayManager.showBlurPatches(rects, badge)
            val now = System.currentTimeMillis()
            if (now - lastBlurNoticeMs > 10_000L) {
                lastBlurNoticeMs = now
                app.repository.recordInfractionAndCheckLockdown(
                    eventType = GuardEventType.VISUAL_CONTENT_DETECTED,
                    title = "Visual Content Blurred",
                    detail = "Sensitive visual region covered automatically.",
                    countsAsWarning = false
                )
            }
        }
    }

    private fun buildStatusNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            this,
            2003,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, SelfGuardApplication.CHANNEL_GUARD_STATUS)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle("Visual Screen Shield Active")
            .setContentText("Scanning screen on-device for sensitive imagery")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pending)
            .build()
    }

    private fun cleanupProjection() {
        _isRunning.value = false
        scanJob?.cancel()
        scanJob = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { reusableBitmap?.recycle() }
        reusableBitmap = null
        runCatching {
            mediaProjection?.unregisterCallback(projectionCallback)
            mediaProjection?.stop()
        }
        mediaProjection = null
    }

    override fun onDestroy() {
        cleanupProjection()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val NOTIFICATION_ID = 2003
        const val ACTION_START = "com.example.action.VISUAL_START"
        const val ACTION_STOP = "com.example.action.VISUAL_STOP"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"

        private val _isRunning = MutableStateFlow(false)
        val isRunningFlow = _isRunning.asStateFlow()

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, VisualGuardService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, VisualGuardService::class.java).apply { action = ACTION_STOP }
            runCatching { context.startService(intent) }
        }
    }
}
