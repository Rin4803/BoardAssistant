package com.rin4803.boardassistant.capture

import android.app.*
import android.content.*
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import com.rin4803.boardassistant.vision.BoardAnalyzer

class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var width = 0; private var height = 0
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel(); startForeground(41, notification())
        if (intent?.hasExtra("resultCode") == true) startCapture(intent)
        return START_NOT_STICKY
    }
    private fun startCapture(i: Intent) {
        width = i.getIntExtra("width", 720); height = i.getIntExtra("height", 1280)
        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mgr.getMediaProjection(i.getIntExtra("resultCode", Activity.RESULT_CANCELED), i.getParcelableExtra("data")!!)
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        projection!!.createVirtualDisplay("BoardAssistant", width, height, resources.displayMetrics.densityDpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader!!.surface, null, null)
        reader!!.setOnImageAvailableListener({ r -> r.acquireLatestImage()?.use { image ->
            val plane = image.planes[0]; val buffer = plane.buffer; val bmp = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(buffer); val result = BoardAnalyzer.analyze(bmp)
            sendBroadcast(Intent(ACTION_BOARD).setPackage(packageName).putExtra("size", result.size).putExtra("confidence", result.confidence).putExtra("grid", result.cells.flatten().joinToString(",")))
            bmp.recycle()
        } }, Handler(Looper.getMainLooper()))
    }
    private fun createChannel() { if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("capture", "Screen capture", NotificationManager.IMPORTANCE_LOW)) }
    private fun notification() = Notification.Builder(this, "capture").setContentTitle("BoardAssistant").setContentText("กำลังอ่านหน้าจอแบบออฟไลน์").setSmallIcon(android.R.drawable.ic_menu_view).build()
    override fun onBind(intent: Intent?) = null
    override fun onDestroy() { reader?.close(); projection?.stop(); super.onDestroy() }
    companion object { const val ACTION_BOARD = "com.rin4803.boardassistant.BOARD_RESULT" }
}
