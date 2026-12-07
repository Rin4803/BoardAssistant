package com.rin4803.boardassistant.service

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.IBinder
import android.view.View
import android.view.WindowManager
import com.rin4803.boardassistant.capture.BoardFrameProcessor
import com.rin4803.boardassistant.capture.ScreenCaptureService
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class BoardOverlayService : Service() {
    private lateinit var windowManager: WindowManager
    private lateinit var view: BoardView
    private var receiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                BoardFrameProcessor.ACTION_BOARD, ScreenCaptureService.ACTION_BOARD -> {
                    view.update(
                        intent.getFloatExtra("left", -1f),
                        intent.getFloatExtra("top", -1f),
                        intent.getFloatExtra("right", -1f),
                        intent.getFloatExtra("bottom", -1f),
                        intent.getIntExtra("size", 0),
                        intent.getFloatExtra("detectionConfidence", 0f),
                        intent.getIntExtra("stableFrames", 0),
                        intent.getBooleanExtra("piecesComplete", false),
                        intent.getFloatExtra("piecesConfidence", 0f),
                        intent.getIntExtra("unknownSquares", 64),
                        intent.getStringExtra("pieces").orEmpty(),
                        intent.getStringExtra("gameMode").orEmpty(),
                        intent.getStringExtra("ruleLabel").orEmpty(),
                        intent.getStringExtra("analysisStatus").orEmpty()
                    )
                }
                BoardFrameProcessor.ACTION_ANALYSIS, ScreenCaptureService.ACTION_ANALYSIS -> {
                    view.setAnalysis(
                        intent.getFloatExtra("left", -1f),
                        intent.getFloatExtra("top", -1f),
                        intent.getFloatExtra("right", -1f),
                        intent.getFloatExtra("bottom", -1f),
                        intent.getStringArrayListExtra("moves") ?: arrayListOf()
                    )
                }
                FloatingMenuService.ACTION_OVERLAY_OPTIONS -> view.invalidate()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        view = BoardView(this)
        val params = WindowManager.LayoutParams(
            -1,
            -1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            android.graphics.PixelFormat.TRANSLUCENT
        )
        windowManager.addView(view, params)

        val filter = IntentFilter().apply {
            addAction(BoardFrameProcessor.ACTION_BOARD)
            addAction(BoardFrameProcessor.ACTION_ANALYSIS)
            addAction(ScreenCaptureService.ACTION_BOARD)
            addAction(ScreenCaptureService.ACTION_ANALYSIS)
            addAction(FloatingMenuService.ACTION_OVERLAY_OPTIONS)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(receiver, filter)
        }
        receiverRegistered = true
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            try { unregisterReceiver(receiver) } catch (_: IllegalArgumentException) {}
            receiverRegistered = false
        }
        try { windowManager.removeView(view) } catch (_: RuntimeException) {}
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private class BoardView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var boardRect = RectF()
        private var analysisRect = RectF()
        private var boardSize = 8
        private var label = "กำลังค้นหากระดานอัตโนมัติ"
        private var gameMode = "checkers"
        private var pieces = ""
        private var piecesComplete = false
        private var moves: List<String> = emptyList()

        fun update(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            size: Int,
            confidence: Float,
            stable: Int,
            complete: Boolean,
            pieceConfidence: Float,
            unknown: Int,
            pieceRows: String,
            selectedGameMode: String,
            selectedRule: String,
            status: String
        ) {
            boardRect = if (left >= 0f && right > left && bottom > top) {
                RectF(left, top, right, bottom)
            } else {
                RectF()
            }
            boardSize = size.coerceIn(0, 10)
            gameMode = selectedGameMode
            pieces = pieceRows
            piecesComplete = complete
            if (boardRect.isEmpty) {
                moves = emptyList()
                analysisRect = RectF()
            } else if (!complete) {
                // Do not leave arrows from a previous position over a new or unread board.
                moves = emptyList()
                analysisRect = RectF()
            }

            label = when {
                status.isNotBlank() -> status
                size <= 0 -> "ยังไม่พบกระดาน • กำลังค้นหาอัตโนมัติ"
                selectedGameMode == "checkers" -> "พบกระดานหมากฮอส $selectedRule • รอระบบอ่านตัวหมาก"
                !complete -> "พบกระดาน ${size}×${size} • ยังอ่านหมากไม่ครบ ($unknown ช่อง)"
                else -> "อ่านหมากแล้ว • %.0f%% • ภาพนิ่ง $stable เฟรม".format(pieceConfidence * 100f)
            }
            invalidate()
        }

        fun setAnalysis(left: Float, top: Float, right: Float, bottom: Float, newMoves: ArrayList<String>) {
            analysisRect = if (left >= 0f && right > left && bottom > top) {
                RectF(left, top, right, bottom)
            } else {
                RectF()
            }
            moves = newMoves.filter { move ->
                move.length >= 4 && move.length % 2 == 0 &&
                    (0 until move.length step 2).all { p ->
                        move[p] in 'a'..'h' && move[p + 1] in '1'..'8'
                    }
            }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            drawBoardGrid(canvas)
            if (piecesComplete && boardSize == 8 &&
                context.getSharedPreferences("floating_menu", MODE_PRIVATE).getBoolean("pieces_on", true)
            ) {
                if (gameMode == "checkers") drawCheckersPieces(canvas) else drawPieces(canvas)
            }

            val arrowsEnabled = context.getSharedPreferences("floating_menu", MODE_PRIVATE)
                .getBoolean("arrows_on", true)
            val arrowBoard = if (!analysisRect.isEmpty) analysisRect else boardRect
            if (arrowsEnabled && !arrowBoard.isEmpty) {
                drawArrows(canvas, arrowBoard)
            }
            drawStatus(canvas)
        }

        private fun drawBoardGrid(canvas: Canvas) {
            if (boardRect.isEmpty || boardSize <= 0) return
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2.dp()
            paint.color = 0xDD4BE0B5.toInt()
            canvas.drawRoundRect(boardRect, 4.dp(), 4.dp(), paint)
            for (index in 1 until boardSize) {
                val x = boardRect.left + boardRect.width() * index / boardSize.toFloat()
                val y = boardRect.top + boardRect.height() * index / boardSize.toFloat()
                canvas.drawLine(x, boardRect.top, x, boardRect.bottom, paint)
                canvas.drawLine(boardRect.left, y, boardRect.right, y, paint)
            }
        }

        private fun drawCheckersPieces(canvas: Canvas) {
            val rows = pieces.split("/")
            if (rows.size != 8 || rows.any { it.length != 8 }) return
            val cellWidth = boardRect.width() / 8f
            val cellHeight = boardRect.height() / 8f
            for (row in 0 until 8) for (col in 0 until 8) {
                val piece = rows[row][col]
                if (piece == '.') continue
                val cx = boardRect.left + (col + 0.5f) * cellWidth
                val cy = boardRect.top + (row + 0.5f) * cellHeight
                val radius = minOf(cellWidth, cellHeight) * 0.34f
                paint.style = Paint.Style.FILL
                paint.color = if (piece == 'r' || piece == 'R') 0xFFE5443D.toInt() else 0xFF24242D.toInt()
                paint.setShadowLayer(4.dp(), 1.dp(), 2.dp(), Color.BLACK)
                canvas.drawCircle(cx, cy, radius, paint)
                paint.clearShadowLayer()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2.dp()
                paint.color = if (piece == 'r' || piece == 'R') 0xFFFFB0A8.toInt() else 0xFFB8B8C2.toInt()
                canvas.drawCircle(cx, cy, radius * 0.82f, paint)
                if (piece == 'R' || piece == 'B') {
                    paint.style = Paint.Style.FILL
                    paint.textAlign = Paint.Align.CENTER
                    paint.textSize = radius * 1.15f
                    paint.typeface = android.graphics.Typeface.DEFAULT_BOLD
                    paint.color = 0xFFFFD76A.toInt()
                    canvas.drawText("♛", cx, cy - (paint.ascent() + paint.descent()) / 2f, paint)
                }
            }
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.LEFT
        }

        private fun drawPieces(canvas: Canvas) {
            val rows = pieces.split("/")
            if (rows.size != 8 || rows.any { it.length != 8 }) return
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = boardRect.width() / 8f * 0.58f
            paint.typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            paint.setShadowLayer(3.dp(), 1.dp(), 2.dp(), Color.BLACK)

            for (row in 0 until 8) for (col in 0 until 8) {
                val piece = rows[row][col]
                if (piece == '.') continue
                val glyph = when (piece) {
                    'K' -> "♔"; 'Q' -> "♕"; 'R' -> "♖"; 'B' -> "♗"; 'N' -> "♘"; 'P' -> "♙"
                    'k' -> "♚"; 'q' -> "♛"; 'r' -> "♜"; 'b' -> "♝"; 'n' -> "♞"; 'p' -> "♟"
                    else -> continue
                }
                val x = boardRect.left + boardRect.width() * (col + 0.5f) / 8f
                val y = boardRect.top + boardRect.height() * (row + 0.5f) / 8f - (paint.ascent() + paint.descent()) / 2f
                paint.color = if (piece.isUpperCase()) 0xFFF8F6EE.toInt() else 0xFF171522.toInt()
                canvas.drawText(glyph, x, y, paint)
            }
            paint.clearShadowLayer()
            paint.textAlign = Paint.Align.LEFT
        }

        private fun drawStatus(canvas: Canvas) {
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.LEFT
            paint.textSize = 13.dp()
            paint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            val maxWidth = (width - 24.dp()).coerceAtLeast(100.dp()).toFloat()
            val maxLines = label.lines().take(2)
            var y = 24.dp().toFloat()
            for (line in maxLines) {
                val fitted = android.text.TextUtils.ellipsize(
                    line,
                    android.text.TextPaint(paint),
                    maxWidth,
                    android.text.TextUtils.TruncateAt.END
                ).toString()
                val lineWidth = paint.measureText(fitted)
                val bounds = RectF(10.dp().toFloat(), y - 17.dp(), 22.dp() + lineWidth, y + 5.dp())
                paint.color = 0xCC111027.toInt()
                canvas.drawRoundRect(bounds, 7.dp(), 7.dp(), paint)
                paint.color = Color.WHITE
                canvas.drawText(fitted, 16.dp().toFloat(), y, paint)
                y += 19.dp()
            }
        }

        private fun drawArrows(canvas: Canvas, board: RectF) {
            for ((index, move) in moves.take(3).withIndex()) {
                val squares = move.chunked(2)
                for (segment in 0 until squares.lastIndex) {
                    val from = squarePoint(board, squares[segment])
                    val to = squarePoint(board, squares[segment + 1])
                    paint.color = if (index == 0) 0xEE20A5F8.toInt() else 0xDD7CC8FF.toInt()
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = (if (index == 0) 8 else 5).dp()
                    paint.strokeCap = Paint.Cap.ROUND
                    paint.strokeJoin = Paint.Join.ROUND
                    canvas.drawLine(from.first, from.second, to.first, to.second, paint)

                    val angle = atan2((to.second - from.second).toDouble(), (to.first - from.first).toDouble())
                    val size = 18.dp().toDouble()
                    val left = Pair(
                        to.first.toDouble() - size * cos(angle - .5),
                        to.second.toDouble() - size * sin(angle - .5)
                    )
                    val right = Pair(
                        to.first.toDouble() - size * cos(angle + .5),
                        to.second.toDouble() - size * sin(angle + .5)
                    )
                    val arrowHead = Path().apply {
                        moveTo(to.first, to.second)
                        lineTo(left.first.toFloat(), left.second.toFloat())
                        lineTo(right.first.toFloat(), right.second.toFloat())
                        close()
                    }
                    paint.style = Paint.Style.FILL
                    canvas.drawPath(arrowHead, paint)
                    canvas.drawCircle(from.first, from.second, 5.dp(), paint)
                }
            }
        }

        private fun squarePoint(board: RectF, square: String): Pair<Float, Float> {
            val file = square[0] - 'a'
            val rank = square[1] - '0'
            if (file !in 0 until boardSize || rank !in 1..boardSize) {
                return Pair(board.centerX(), board.centerY())
            }
            val row = boardSize - rank
            return Pair(
                board.left + board.width() * (file + .5f) / boardSize.toFloat(),
                board.top + board.height() * (row + .5f) / boardSize.toFloat()
            )
        }

        private fun Int.dp() = (this * resources.displayMetrics.density).roundToInt().toFloat()
    }
}
