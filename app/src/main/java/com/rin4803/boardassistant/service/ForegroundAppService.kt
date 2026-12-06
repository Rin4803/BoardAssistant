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
import com.rin4803.boardassistant.vision.AccessibilityBoardReader
import java.util.concurrent.Executors

class ForegroundAppService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private val screenshotExecutor = Executors.newSingleThreadExecutor()
    private var processor: BoardFrameProcessor? = null
    private var foregroundPackage: String? = null
    private var accessibilityBoardActive = false
    private var screenshotPending = false
    private var scanEnabled = true
    private var scanReceiverRegistered = false

    private val scanReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != FloatingMenuService.ACTION_SCAN) return
            setScanningEnabled(intent.getBooleanExtra("enabled", true))
        }
    }

    private val screenshotLoop = object : Runnable {
        override fun run() {
            if (!scanEnabled) return
            if (
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                foregroundPackage != null &&
                foregroundPackage != packageName &&
                !accessibilityBoardActive &&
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
        val filter = IntentFilter(FloatingMenuService.ACTION_SCAN)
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
            foregroundPackage = pkg
            accessibilityBoardActive = false
        }

        val app = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) {
            pkg
        }
        val root = rootInActiveWindow
        val summary = StringBuilder()
        collectText(root, summary, 0)
        val accessibleBoard = AccessibilityBoardReader.read(root)
        if (accessibleBoard != null) {
            accessibilityBoardActive = true
            processor?.processAccessibleBoard(accessibleBoard)
        }
        root?.recycle()
        sendBroadcast(
            Intent(ACTION_FOREGROUND_APP).setPackage(packageName)
                .putExtra("package", pkg)
                .putExtra("label", app)
                .putExtra("windowClass", event.className?.toString() ?: "")
                .putExtra("contentSummary", summary.toString().take(1200))
        )
    }

    private fun requestScreenshot() {
        if (!scanEnabled || screenshotPending || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        screenshotPending = true
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, screenshotExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(result: ScreenshotResult) {
                    screenshotPending = false
                    val hardware = result.hardwareBuffer
                    val wrapped = Bitmap.wrapHardwareBuffer(hardware, result.colorSpace)
                    val bitmap = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                    wrapped?.recycle()
                    hardware.close()
                    if (scanEnabled && bitmap != null) processor?.process(bitmap) else bitmap?.recycle()
                }

                override fun onFailure(errorCode: Int) {
                    screenshotPending = false
                }
            })
        } catch (_: Exception) {
            screenshotPending = false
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
            collectText(node.getChild(i), out, depth + 1)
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
        processor?.close()
        super.onDestroy()
    }

    companion object {
        const val ACTION_FOREGROUND_APP = "com.rin4803.boardassistant.FOREGROUND_APP"
    }
}
