package com.rin4803.boardassistant.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import com.rin4803.boardassistant.capture.BoardFrameProcessor
import com.rin4803.boardassistant.engine.GameRules
import com.rin4803.boardassistant.vision.AccessibilityBoardReader
import java.util.concurrent.Executors

class ForegroundAppService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val screenshotExecutor = Executors.newSingleThreadExecutor()
    private var processor: BoardFrameProcessor? = null
    private var foregroundPackage: String? = null
    @Volatile private var latestAccessibilityReading: AccessibilityBoardReader.Reading? = null
    @Volatile private var latestAccessibilityPackage: String? = null
    @Volatile private var latestAccessibilityReadAt = 0L
    private var screenshotAccessibilityReading: AccessibilityBoardReader.Reading? = null
    private var screenshotAccessibilityReadAt = 0L
    private var screenshotRequestedPackage: String? = null
    private var lastNodeReadAt = 0L
    private var screenshotPending = false
    private var scanEnabled = true
    private var scanReceiverRegistered = false

    private val scanReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                FloatingMenuService.ACTION_SCAN ->
                    setScanningEnabled(intent.getBooleanExtra("enabled", true))
                FloatingMenuService.ACTION_OVERLAY_OPTIONS -> {
                    val pkg = foregroundPackage
                    val root = rootInActiveWindow
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (root != null) {
                        try {
                            if (pkg != null && root.packageName?.toString() == pkg) {
                                val analysisPreferences = getSharedPreferences("analysis_settings", MODE_PRIVATE)
                                val selectedGameMode = if (GameRules.autoDetectEnabled(analysisPreferences)) {
                                    null
                                } else {
                                    GameRules.mode(analysisPreferences)
                                }
                                latestAccessibilityReading = runCatching {
                                    AccessibilityBoardReader.read(root, pkg, selectedGameMode)
                                }.getOrNull()
                                latestAccessibilityPackage = pkg
                                latestAccessibilityReadAt = now
                                lastNodeReadAt = now
                            } else if (pkg == null) {
                                latestAccessibilityReading = null
                                latestAccessibilityPackage = null
                                latestAccessibilityReadAt = 0L
                                lastNodeReadAt = 0L
                            }
                        } finally {
                            root.recycle()
                        }
                    } else {
                        latestAccessibilityReading = null
                        latestAccessibilityPackage = null
                        latestAccessibilityReadAt = 0L
                        lastNodeReadAt = 0L
                    }
                    screenshotAccessibilityReading = null
                    screenshotAccessibilityReadAt = 0L
                    screenshotRequestedPackage = null
                }
            }
        }
    }

    private val screenshotLoop = object : Runnable {
        override fun run() {
            if (!scanEnabled) return
            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                foregroundPackage != null &&
                foregroundPackage != packageName &&
                !screenshotPending
            ) {
                requestScreenshot()
            }
            handler.postDelayed(this, 700L)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            processor = BoardFrameProcessor(this)
            scanEnabled = getSharedPreferences("floating_menu", MODE_PRIVATE)
                .getBoolean("scan_on", true)
            registerScanReceiver()
            if (scanEnabled) handler.post(screenshotLoop)
        }
    }

    private fun registerScanReceiver() {
        if (scanReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(FloatingMenuService.ACTION_SCAN)
            addAction(FloatingMenuService.ACTION_OVERLAY_OPTIONS)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(scanReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(scanReceiver, filter)
        }
        scanReceiverRegistered = true
    }

    private fun setScanningEnabled(enabled: Boolean) {
        scanEnabled = enabled
        if (!enabled) {
            latestAccessibilityReading = null
            latestAccessibilityPackage = null
            latestAccessibilityReadAt = 0L
            screenshotAccessibilityReading = null
            screenshotAccessibilityReadAt = 0L
            screenshotRequestedPackage = null
        }
        handler.removeCallbacks(screenshotLoop)
        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            handler.post(screenshotLoop)
        } else if (!enabled) {
            processor?.let {
                sendBroadcast(
                    Intent(BoardFrameProcessor.ACTION_BOARD).setPackage(packageName)
                        .putExtra("size", 0)
                        .putExtra("left", -1f).putExtra("top", -1f)
                        .putExtra("right", -1f).putExtra("bottom", -1f)
                        .putExtra("piecesComplete", false)
                        .putExtra("unknownSquares", 0)
                        .putExtra("analysisStatus", "หยุดอ่านหน้าจอแล้ว")
                )
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == packageName) return

        if (foregroundPackage != pkg) {
            latestAccessibilityReading = null
            latestAccessibilityPackage = null
            latestAccessibilityReadAt = 0L
            lastNodeReadAt = 0L
        }
        foregroundPackage = pkg

        val app = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) {
            pkg
        }

        val now = android.os.SystemClock.elapsedRealtime()
        val root = rootInActiveWindow
        val summary = StringBuilder()
        try {
            // Accessibility events can arrive many times per frame. Limit tree walks while
            // still refreshing quickly enough to catch a move before the next screenshot.
            if (scanEnabled && root != null && now - lastNodeReadAt >= 250L) {
                lastNodeReadAt = now
                val analysisPreferences = getSharedPreferences("analysis_settings", MODE_PRIVATE)
                val selectedGameMode = if (GameRules.autoDetectEnabled(analysisPreferences)) {
                    null
                } else {
                    GameRules.mode(analysisPreferences)
                }
                val reading = AccessibilityBoardReader.read(root, pkg, selectedGameMode)
                if (reading != null && reading.complete) {
                    latestAccessibilityReading = reading
                    latestAccessibilityPackage = pkg
                    latestAccessibilityReadAt = now
                } else {
                    // A partial or transitioning accessibility tree must never reuse the
                    // previous position; doing so could display an arrow for a stale move.
                    latestAccessibilityReading = null
                    latestAccessibilityPackage = null
                    latestAccessibilityReadAt = 0L
                }
            }
            if (scanEnabled) collectText(root, summary, 0)
        } finally {
            root?.let {
                @Suppress("DEPRECATION")
                it.recycle()
            }
        }

        sendBroadcast(
            Intent(ACTION_FOREGROUND_APP).setPackage(packageName)
                .putExtra("package", pkg)
                .putExtra("label", app)
                .putExtra("windowClass", event.className?.toString() ?: "")
                .putExtra("contentSummary", summary.toString().take(1200))
                .putExtra("accessibilityBoardReady", latestAccessibilityPackage == pkg && latestAccessibilityReading != null)
                .putExtra("accessibilityBoardSource", latestAccessibilityReading?.source.orEmpty())
        )
    }

    private fun requestScreenshot() {
        if (!scanEnabled || screenshotPending || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        screenshotPending = true
        val requestTime = android.os.SystemClock.elapsedRealtime()
        screenshotAccessibilityReading = latestAccessibilityReading
        screenshotAccessibilityReadAt = latestAccessibilityReadAt
        screenshotRequestedPackage = foregroundPackage
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, screenshotExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    screenshotPending = false
                    val hardware = result.hardwareBuffer
                    val wrapped = Bitmap.wrapHardwareBuffer(hardware, result.colorSpace)
                    val bitmap = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                    wrapped?.recycle()
                    hardware.close()
                    val reading = screenshotAccessibilityReading?.takeIf {
                        screenshotRequestedPackage == foregroundPackage &&
                            screenshotRequestedPackage == it.sourcePackage &&
                            requestTime - screenshotAccessibilityReadAt in 0..1600L
                    }
                    screenshotAccessibilityReading = null
                    screenshotAccessibilityReadAt = 0L
                    screenshotRequestedPackage = null
                    if (scanEnabled && bitmap != null) processor?.process(bitmap, reading) else bitmap?.recycle()
                }

                override fun onFailure(errorCode: Int) {
                    screenshotPending = false
                    screenshotAccessibilityReading = null
                    screenshotAccessibilityReadAt = 0L
                    screenshotRequestedPackage = null
                }
            })
        } catch (_: Exception) {
            screenshotPending = false
            screenshotAccessibilityReading = null
            screenshotAccessibilityReadAt = 0L
            screenshotRequestedPackage = null
        }
    }

    private fun collectText(
        node: android.view.accessibility.AccessibilityNodeInfo?,
        out: StringBuilder,
        depth: Int
    ) {
        if (node == null || depth > 8 || out.length > 1200) return
        val text = node.text?.toString()?.trim().orEmpty()
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        if (text.isNotEmpty()) out.append(text).append(' ')
        if (desc.isNotEmpty()) out.append(desc).append(' ')
        for (i in 0 until node.childCount) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            try {
                collectText(child, out, depth + 1)
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        handler.removeCallbacks(screenshotLoop)
        if (scanReceiverRegistered) {
            try {
                unregisterReceiver(scanReceiver)
            } catch (_: IllegalArgumentException) {
                // Ignore if Android already unregistered the receiver.
            }
            scanReceiverRegistered = false
        }
        screenshotExecutor.shutdownNow()
        latestAccessibilityReading = null
        latestAccessibilityPackage = null
        screenshotAccessibilityReading = null
        processor?.close()
        super.onDestroy()
    }

    companion object {
        const val ACTION_FOREGROUND_APP = "com.rin4803.boardassistant.FOREGROUND_APP"
    }
}
