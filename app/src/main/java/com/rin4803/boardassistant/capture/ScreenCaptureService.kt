package com.rin4803.boardassistant.capture

import android.app.*
import android.content.*
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.graphics.RectF
import com.rin4803.boardassistant.vision.BoardAnalyzer
import com.rin4803.boardassistant.vision.AutoBoardDetector
import com.rin4803.boardassistant.vision.ChessComPieceRecognizer
import com.rin4803.boardassistant.engine.ChessPosition
import com.rin4803.boardassistant.engine.EngineManager
import java.util.concurrent.Executors

class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var width = 0; private var height = 0
    private var detectedRect: RectF? = null
    private var detectedGrid = 8
    private var detectedConfidence = 0f
    private var lastDetectAt = 0L
    private var lastFrameSignature: Long? = null
    private var stableFrames = 0
    private var recognizer: ChessComPieceRecognizer? = null
    private val analysisExecutor = Executors.newSingleThreadExecutor()
    private var engineManager: EngineManager? = null
    private var lastFen: String? = null
    private var previousPieces: String? = null
    private var whiteToMove = true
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
            bmp.copyPixelsFromBuffer(buffer)
            if (SystemClock.elapsedRealtime() - lastDetectAt > 1500L || detectedRect == null) {
                AutoBoardDetector.detect(bmp)?.let { d -> detectedRect = d.rect; detectedGrid = d.gridSize; detectedConfidence = d.confidence }
                lastDetectAt = SystemClock.elapsedRealtime()
            }
            val r = detectedRect
            val result = if (r != null) BoardAnalyzer.analyze(bmp, r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt(), detectedGrid) else null
            val signature = r?.let { frameSignature(bmp, it) }
            if (signature != null && signature == lastFrameSignature) stableFrames++ else stableFrames = 1
            lastFrameSignature = signature
            val pieces = if (r != null && detectedGrid == 8 && stableFrames >= 2) {
                recognizer ?: ChessComPieceRecognizer(this).also { recognizer = it }
            } else null
            val pieceResult = if (pieces != null && r != null) pieces.recognize(bmp, r.left.toInt(), r.top.toInt(), r.right.toInt(), r.bottom.toInt()) else null
            val pieceRows = pieceResult?.board?.joinToString("/") { String(it) }
            var fen: String? = null
            if (pieceResult?.complete == true && pieceRows != null) {
                if (previousPieces != null && previousPieces != pieceRows) whiteToMove = !whiteToMove
                previousPieces = pieceRows
                fen = ChessPosition(pieceResult.board, whiteToMove).fen()
                if (fen != lastFen) {
                    lastFen = fen
                    val position = ChessPosition(pieceResult.board.map { it.copyOf() }.toTypedArray(), whiteToMove)
                    val boardRect = r
                    analysisExecutor.execute {
                        val lines = (engineManager ?: EngineManager(this).also { engineManager = it }).analyse(position)
                        val moves = ArrayList(lines.map { it.move })
                        val scores = ArrayList(lines.map { (it.scoreCp ?: 0).toString() })
                        sendBroadcast(Intent(ACTION_ANALYSIS).setPackage(packageName)
                            .putStringArrayListExtra("moves", moves)
                            .putStringArrayListExtra("scores", scores)
                            .putExtra("fen", position.fen())
                            .putExtra("left", boardRect?.left ?: -1f).putExtra("top", boardRect?.top ?: -1f)
                            .putExtra("right", boardRect?.right ?: -1f).putExtra("bottom", boardRect?.bottom ?: -1f))
                    }
                }
            }
            val out = Intent(ACTION_BOARD).setPackage(packageName)
                .putExtra("size", result?.size ?: 0)
                .putExtra("confidence", result?.confidence ?: 0f)
                .putExtra("detectionConfidence", detectedConfidence)
                .putExtra("stableFrames", stableFrames)
                .putExtra("left", r?.left ?: -1f).putExtra("top", r?.top ?: -1f)
                .putExtra("right", r?.right ?: -1f).putExtra("bottom", r?.bottom ?: -1f)
                .putExtra("grid", result?.cells?.flatten()?.joinToString(",") ?: "ยังไม่พบกระดาน")
                .putExtra("pieces", pieceRows ?: "")
                .putExtra("fen", fen ?: "")
                .putExtra("sideToMove", if (whiteToMove) "white" else "black")
                .putExtra("piecesConfidence", pieceResult?.confidence ?: 0f)
                .putExtra("piecesComplete", pieceResult?.complete == true)
                .putExtra("unknownSquares", pieceResult?.unknownSquares ?: 64)
            sendBroadcast(out)
            bmp.recycle()
        } }, Handler(Looper.getMainLooper()))
    }
    private fun frameSignature(bitmap: android.graphics.Bitmap, rect: RectF): Long {
        var hash = 1125899906842597L
        val left = rect.left.toInt().coerceIn(0, bitmap.width - 1)
        val top = rect.top.toInt().coerceIn(0, bitmap.height - 1)
        val right = rect.right.toInt().coerceIn(left + 1, bitmap.width)
        val bottom = rect.bottom.toInt().coerceIn(top + 1, bitmap.height)
        for (row in 0 until 8) for (col in 0 until 8) {
            val x = left + ((col + .5f) * (right - left) / 8f).toInt()
            val y = top + ((row + .5f) * (bottom - top) / 8f).toInt()
            hash = hash * 31 + bitmap.getPixel(x.coerceIn(0, bitmap.width - 1), y.coerceIn(0, bitmap.height - 1))
        }
        return hash
    }
    private fun createChannel() { if (Build.VERSION.SDK_INT >= 26) getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("capture", "Screen capture", NotificationManager.IMPORTANCE_LOW)) }
    private fun notification() = Notification.Builder(this, "capture").setContentTitle("BoardAssistant").setContentText("กำลังอ่านหน้าจอแบบออฟไลน์").setSmallIcon(android.R.drawable.ic_menu_view).build()
    override fun onBind(intent: Intent?) = null
    override fun onDestroy() { reader?.close(); projection?.stop(); analysisExecutor.shutdownNow(); engineManager?.close(); super.onDestroy() }
    companion object {
        const val ACTION_BOARD = "com.rin4803.boardassistant.BOARD_RESULT"
        const val ACTION_ANALYSIS = "com.rin4803.boardassistant.ANALYSIS_RESULT"
    }
}
