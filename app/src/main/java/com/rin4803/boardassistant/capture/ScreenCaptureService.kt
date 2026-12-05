package com.rin4803.boardassistant.capture

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.rin4803.boardassistant.service.FloatingMenuService

/** Optional MediaProjection fallback. The normal path uses Accessibility screenshots. */
class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var scanEnabled = true
    private var scanReceiverRegistered = false
    private val scanReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == FloatingMenuService.ACTION_SCAN) {
                setScanningEnabled(intent.getBooleanExtra("enabled", true))
            }
        }
    }
    private var width = 0
    private var height = 0
    private var frameProcessor: BoardFrameProcessor? = null

    override fun onCreate() {
        super.onCreate()
        scanEnabled = getSharedPreferences("floating_menu", Context.MODE_PRIVATE)
            .getBoolean("scan_on", true)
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
        lastFrameSignature = null
        stableFrames = 0
        virtualDisplay?.setSurface(if (enabled) reader?.surface else null)
        if (!enabled) {
            sendBroadcast(
                Intent(ACTION_BOARD).setPackage(packageName)
                    .putExtra("size", 0)
                    .putExtra("left", -1f).putExtra("top", -1f)
                    .putExtra("right", -1f).putExtra("bottom", -1f)
                    .putExtra("piecesComplete", false)
                    .putExtra("unknownSquares", 0)
                    .putExtra("analysisStatus", "หยุดอ่านหน้าจอแล้ว")
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        startForeground(41, notification())
        if (intent?.hasExtra("resultCode") == true) {
            getSharedPreferences("floating_menu", Context.MODE_PRIVATE)
                .edit().putBoolean("capture_active", true).apply()
            startCapture(intent)
        }
        return START_NOT_STICKY
    }

    private fun startCapture(intent: Intent) {
        width = intent.getIntExtra("width", 720)
        height = intent.getIntExtra("height", 1280)
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(
            intent.getIntExtra("resultCode", Activity.RESULT_CANCELED),
            intent.getParcelableExtra("data")!!
        )
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        virtualDisplay = projection!!.createVirtualDisplay(
            "BoardAssistant",
            width,
            height,
            resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            if (scanEnabled) reader!!.surface else null,
            null,
            null
        )

        frameProcessor = BoardFrameProcessor(applicationContext)
        reader!!.setOnImageAvailableListener({ imageReader ->
            imageReader.acquireLatestImage()?.use { image ->
                if (!scanEnabled) return@use

                // ImageReader rows may contain padding. Copy using rowStride first,
                // then crop to the actual screen width before processing.
                val plane = image.planes[0]
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val paddedWidth = (rowStride / pixelStride).coerceAtLeast(width)
                val padded = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
                try {
                    plane.buffer.rewind()
                    padded.copyPixelsFromBuffer(plane.buffer)
                    val frame = if (paddedWidth == width) padded else
                        Bitmap.createBitmap(padded, 0, 0, width, height)
                    if (frame !== padded) padded.recycle()
                    frameProcessor?.process(frame) ?: frame.recycle()
                } catch (error: Exception) {
                    if (!padded.isRecycled) padded.recycle()
                    sendBroadcast(
                        Intent(ACTION_BOARD).setPackage(packageName)
                            .putExtra("size", 0)
                            .putExtra("analysisStatus", "อ่านภาพหน้าจอไม่สำเร็จ • ลองเริ่มอ่านใหม่")
                    )
                }
            }
        }, Handler(Looper.getMainLooper()))
    }

    private fun resolvePlayerSide(
        board: Array<CharArray>,
        preferences: android.content.SharedPreferences
    ): Boolean {
        val side = preferences.getString("player_side", "auto")
        if (side == "white") return true
        if (side == "black") return false
        var white = 0
        var black = 0
        for (row in 6..7) for (piece in board[row]) {
            if (piece.isUpperCase()) white++
            if (piece.isLowerCase()) black++
        }
        return if (white + black > 0) white >= black else true
    }

    private fun frameSignature(bitmap: Bitmap, rect: RectF, grid: Int): Long {
        var hash = 1125899906842597L
        val left = rect.left.toInt().coerceIn(0, bitmap.width - 1)
        val top = rect.top.toInt().coerceIn(0, bitmap.height - 1)
        val right = rect.right.toInt().coerceIn(left + 1, bitmap.width)
        val bottom = rect.bottom.toInt().coerceIn(top + 1, bitmap.height)
        val sampleGrid = grid.coerceIn(2, 10)
        for (row in 0 until sampleGrid) for (col in 0 until sampleGrid) {
            val x = left + ((col + .5f) * (right - left) / sampleGrid).toInt()
            val y = top + ((row + .5f) * (bottom - top) / sampleGrid).toInt()
            hash = hash * 31 + bitmap.getPixel(
                x.coerceIn(0, bitmap.width - 1),
                y.coerceIn(0, bitmap.height - 1)
            )
        }
        return hash
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(NotificationChannel("capture", "Screen capture", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun notification() = Notification.Builder(this, "capture")
        .setContentTitle("BoardAssistant")
        .setContentText("กำลังอ่านหน้าจอแบบออฟไลน์")
        .setSmallIcon(android.R.drawable.ic_menu_view)
        .build()

    override fun onBind(intent: Intent?) = null

    override fun onDestroy() {
        if (scanReceiverRegistered) {
            try { unregisterReceiver(scanReceiver) } catch (_: IllegalArgumentException) {}
            scanReceiverRegistered = false
        }
        reader?.setOnImageAvailableListener(null, null)
        virtualDisplay?.release()
        virtualDisplay = null
        reader?.close()
        reader = null
        projection?.stop()
        projection = null
        frameProcessor?.close()
        frameProcessor = null
        getSharedPreferences("floating_menu", Context.MODE_PRIVATE)
            .edit().putBoolean("capture_active", false).apply()
        super.onDestroy()
    }

    companion object {
        const val ACTION_BOARD = "com.rin4803.boardassistant.BOARD_RESULT"
        const val ACTION_ANALYSIS = "com.rin4803.boardassistant.ANALYSIS_RESULT"
    }
}
