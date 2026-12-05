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
import android.graphics.PixelFormat
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import com.rin4803.boardassistant.engine.ChessPosition
import com.rin4803.boardassistant.engine.EngineManager
import com.rin4803.boardassistant.engine.GameRules
import com.rin4803.boardassistant.service.FloatingMenuService
import com.rin4803.boardassistant.vision.AutoBoardDetector
import com.rin4803.boardassistant.vision.BoardAnalyzer
import com.rin4803.boardassistant.vision.ChessComPieceRecognizer
import java.util.concurrent.Executors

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
    private var playerIsWhite = true
    private var lastRuleToken: String? = null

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

        reader!!.setOnImageAvailableListener({ imageReader ->
            imageReader.acquireLatestImage()?.use { image ->
                if (!scanEnabled) return@use
                val plane = image.planes[0]
                val buffer = plane.buffer
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                bitmap.copyPixelsFromBuffer(buffer)

                val preferences = getSharedPreferences("analysis_settings", Context.MODE_PRIVATE)
                val gameMode = GameRules.mode(preferences)
                val ruleId = GameRules.variantId(preferences, gameMode)
                val rule = GameRules.selectedOption(preferences, gameMode)
                val ruleToken = "$gameMode/$ruleId"

                if (lastRuleToken != ruleToken) {
                    detectedRect = null
                    detectedGrid = rule.boardSize
                    detectedConfidence = 0f
                    lastDetectAt = 0L
                    lastFrameSignature = null
                    stableFrames = 0
                    previousPieces = null
                    lastFen = null
                    whiteToMove = true
                    lastRuleToken = ruleToken
                }

                if (SystemClock.elapsedRealtime() - lastDetectAt > 1500L || detectedRect == null) {
                    AutoBoardDetector.detect(bitmap, rule.boardSize)?.let { detection ->
                        detectedRect = detection.rect
                        detectedGrid = detection.gridSize
                        detectedConfidence = detection.confidence
                    }
                    lastDetectAt = SystemClock.elapsedRealtime()
                }

                val rect = detectedRect?.takeIf { detectedGrid == rule.boardSize }
                val boardResult = if (rect != null) {
                    BoardAnalyzer.analyze(
                        bitmap,
                        rect.left.toInt(), rect.top.toInt(),
                        rect.right.toInt(), rect.bottom.toInt(),
                        detectedGrid
                    )
                } else {
                    null
                }

                val signature = rect?.let { frameSignature(bitmap, it, detectedGrid) }
                stableFrames = if (signature != null && signature == lastFrameSignature) stableFrames + 1 else 1
                lastFrameSignature = signature

                val canAnalyse = GameRules.supportsCurrentAnalysis(preferences) &&
                    rect != null && detectedGrid == 8 && stableFrames >= 2
                val recognizerInstance = if (canAnalyse) {
                    recognizer ?: ChessComPieceRecognizer(this).also { recognizer = it }
                } else {
                    null
                }
                val pieceResult = recognizerInstance?.recognize(
                    bitmap,
                    rect!!.left.toInt(), rect.top.toInt(),
                    rect.right.toInt(), rect.bottom.toInt()
                )
                val pieceRows = pieceResult?.board?.joinToString("/") { String(it) }
                var fen: String? = null

                if (pieceResult?.complete == true && pieceRows != null) {
                    if (previousPieces == null) {
                        playerIsWhite = resolvePlayerSide(pieceResult.board, preferences)
                        whiteToMove = playerIsWhite
                    } else if (previousPieces != pieceRows) {
                        whiteToMove = !whiteToMove
                    }
                    previousPieces = pieceRows
                    fen = ChessPosition(pieceResult.board, whiteToMove).fen()
                    if (fen != lastFen) {
                        lastFen = fen
                        val position = ChessPosition(
                            pieceResult.board.map { it.copyOf() }.toTypedArray(),
                            whiteToMove
                        )
                        val boardRect = rect ?: RectF()
                        analysisExecutor.execute {
                            val lines = (engineManager ?: EngineManager(this).also { engineManager = it })
                                .analyse(position)
                            sendBroadcast(
                                Intent(ACTION_ANALYSIS).setPackage(packageName)
                                    .putStringArrayListExtra("moves", ArrayList(lines.map { it.move }))
                                    .putStringArrayListExtra("scores", ArrayList(lines.map { (it.scoreCp ?: 0).toString() }))
                                    .putExtra("fen", position.fen())
                                    .putExtra("gameMode", gameMode)
                                    .putExtra("ruleId", ruleId)
                                    .putExtra("ruleLabel", rule.title)
                                    .putExtra("left", boardRect.left)
                                    .putExtra("top", boardRect.top)
                                    .putExtra("right", boardRect.right)
                                    .putExtra("bottom", boardRect.bottom)
                            )
                        }
                    }
                }

                val analysisStatus = when {
                    !GameRules.supportsCurrentAnalysis(preferences) -> GameRules.analysisAvailability(preferences)
                    rect == null -> "กำลังค้นหากระดานหมากรุกสากล"
                    pieceResult == null -> "พบกระดานแล้ว • กำลังรอภาพนิ่งเพื่ออ่านตัวหมาก"
                    !pieceResult.complete -> "พบกระดาน • ยังอ่านตัวหมากไม่ครบ ${pieceResult.unknownSquares}/64 ช่อง"
                    else -> "อ่านตัวหมากครบ • พร้อมส่งตำแหน่งให้ Stockfish"
                }

                sendBroadcast(
                    Intent(ACTION_BOARD).setPackage(packageName)
                        .putExtra("size", boardResult?.size ?: 0)
                        .putExtra("confidence", boardResult?.confidence ?: 0f)
                        .putExtra("detectionConfidence", detectedConfidence)
                        .putExtra("stableFrames", stableFrames)
                        .putExtra("left", rect?.left ?: -1f)
                        .putExtra("top", rect?.top ?: -1f)
                        .putExtra("right", rect?.right ?: -1f)
                        .putExtra("bottom", rect?.bottom ?: -1f)
                        .putExtra("grid", boardResult?.cells?.flatten()?.joinToString(",") ?: "ยังไม่พบกระดาน")
                        .putExtra("pieces", pieceRows ?: "")
                        .putExtra("fen", fen ?: "")
                        .putExtra("sideToMove", if (whiteToMove) "white" else "black")
                        .putExtra("piecesConfidence", pieceResult?.confidence ?: 0f)
                        .putExtra("piecesComplete", pieceResult?.complete == true)
                        .putExtra("unknownSquares", pieceResult?.unknownSquares ?: rule.boardSize * rule.boardSize)
                        .putExtra("gameMode", gameMode)
                        .putExtra("ruleId", ruleId)
                        .putExtra("ruleLabel", rule.title)
                        .putExtra("analysisStatus", analysisStatus)
                )
                bitmap.recycle()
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
        virtualDisplay?.release()
        virtualDisplay = null
        reader?.close()
        projection?.stop()
        analysisExecutor.shutdownNow()
        engineManager?.close()
        getSharedPreferences("floating_menu", Context.MODE_PRIVATE)
            .edit().putBoolean("capture_active", false).apply()
        super.onDestroy()
    }

    companion object {
        const val ACTION_BOARD = "com.rin4803.boardassistant.BOARD_RESULT"
        const val ACTION_ANALYSIS = "com.rin4803.boardassistant.ANALYSIS_RESULT"
    }
}
