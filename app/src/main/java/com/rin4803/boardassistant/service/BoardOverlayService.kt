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
                        intent.getStringExtra("analysisStatus").orEmpty(),
                        intent.getBooleanExtra("boardFlipped", false),
                        intent.getStringExtra("positionKey") ?: intent.getStringExtra("fen").orEmpty()
                    )
                }
                BoardFrameProcessor.ACTION_ANALYSIS, ScreenCaptureService.ACTION_ANALYSIS -> {
                    view.setAnalysis(
                        intent.getFloatExtra("left", -1f),
                        intent.getFloatExtra("top", -1f),
                        intent.getFloatExtra("right", -1f),
                        intent.getFloatExtra("bottom", -1f),
                        intent.getStringArrayListExtra("moves") ?: arrayListOf(),
                        intent.getStringExtra("positionKey") ?: intent.getStringExtra("fen").orEmpty()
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
        private var gameMode = "chess"
        private var pieces = ""
        private var piecesComplete = false
        private var boardFlipped = false
        private var positionFen: String = ""
        private var analysisFen: String = ""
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
            status: String,
            flipped: Boolean,
            newFen: String
        ) {
            if (newFen != positionFen) {
                moves = emptyList()
                analysisRect = RectF()
                analysisFen = ""
            }
            positionFen = newFen
            boardRect = if (left >= 0f && right > left && bottom > top) {
                RectF(left, top, right, bottom)
            } else {
                RectF()
            }
            boardSize = size.coerceIn(0, 10)
            gameMode = selectedGameMode
            pieces = pieceRows
            piecesComplete = complete
            boardFlipped = flipped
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

        fun setAnalysis(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            newMoves: ArrayList<String>,
            analysedFen: String
        ) {
            if (analysedFen.isBlank() || analysedFen != positionFen) {
                moves = emptyList()
                analysisRect = RectF()
                analysisFen = ""
                invalidate()
                return
            }
            analysisFen = analysedFen
            analysisRect = if (left >= 0f && right > left && bottom > top) {
                RectF(left, top, right, bottom)
            } else {
                RectF()
            }
            moves = newMoves.filter { isValidMove(it) }
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            drawBoardGrid(canvas)
            if (piecesComplete && boardSize in 8..10 &&
                context.getSharedPreferences("floating_menu", MODE_PRIVATE).getBoolean("pieces_on", true)
            ) {
                if (gameMode == "checkers") drawCheckersPieces(canvas) else if (boardSize == 8) drawChessPieces(canvas)
            }

            val arrowsEnabled = context.getSharedPreferences("floating_menu", MODE_PRIVATE)
                .getBoolean("arrows_on", true)
            val arrowBoard = boardRect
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

        private fun drawChessPieces(canvas: Canvas) {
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
                val displayCol = if (boardFlipped) 7 - col else col
                val displayRow = if (boardFlipped) 7 - row else row
                val x = boardRect.left + boardRect.width() * (displayCol + 0.5f) / 8f
                val y = boardRect.top + boardRect.height() * (displayRow + 0.5f) / 8f - (paint.ascent() + paint.descent()) / 2f
                paint.color = if (piece.isUpperCase()) 0xFFF8F6EE.toInt() else 0xFF171522.toInt()
                canvas.drawText(glyph, x, y, paint)
            }
            paint.clearShadowLayer()
            paint.textAlign = Paint.Align.LEFT
        }


        private fun drawCheckersPieces(canvas: Canvas) {
            val rows = pieces.split("/")
            if (rows.size != boardSize || rows.any { it.length != boardSize }) return
            val cellWidth = boardRect.width() / boardSize.toFloat()
            val cellHeight = boardRect.height() / boardSize.toFloat()
            val pieceSize = minOf(cellWidth, cellHeight)
            val radius = pieceSize * 0.32f

            for (row in 0 until boardSize) for (col in 0 until boardSize) {
                val piece = rows[row][col]
                if (piece !in "wWbB") continue
                val isRed = piece == 'w' || piece == 'W'
                val isKing = piece == 'W' || piece == 'B'
                val displayCol = if (boardFlipped) boardSize - 1 - col else col
                val displayRow = if (boardFlipped) boardSize - 1 - row else row
                val cx = boardRect.left + cellWidth * (displayCol + 0.5f)
                val cy = boardRect.top + cellHeight * (displayRow + 0.5f)

                paint.style = Paint.Style.FILL
                paint.setShadowLayer(3.dp(), 1.dp(), 2.dp(), Color.BLACK)
                paint.color = if (isRed) 0xFFE85B61.toInt() else 0xFF20232D.toInt()
                canvas.drawCircle(cx, cy, radius, paint)

                paint.clearShadowLayer()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 2.dp()
                paint.color = if (isRed) 0xFFFFC2C4.toInt() else 0xFFB7C0D2.toInt()
                canvas.drawCircle(cx, cy, radius, paint)

                if (isKing) {
                    paint.style = Paint.Style.FILL
                    paint.textAlign = Paint.Align.CENTER
                    paint.textSize = pieceSize * 0.42f
                    paint.typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD)
                    paint.color = 0xFFFFE39A.toInt()
                    val crown = "♛"
                    val baseline = cy - (paint.ascent() + paint.descent()) / 2f
                    canvas.drawText(crown, cx, baseline, paint)
                }
                paint.textAlign = Paint.Align.LEFT
            }
            paint.clearShadowLayer()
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

        private fun isValidMove(move: String): Boolean {
            if (move.contains("-")) {
                val squares = move.split("-")
                return squares.size >= 2 && squares.all {
                    Regex("^[a-j](10|[1-9])$").matches(it)
                }
            }
            return move.length >= 4 && move[0] in 'a'..'h' &&
                move[1] in '1'..'8' && move[2] in 'a'..'h' && move[3] in '1'..'8'
        }

        private fun drawArrows(canvas: Canvas, board: RectF) {
            for ((index, move) in moves.take(3).withIndex()) {
                val squares = if (move.contains("-")) {
                    move.split("-")
                } else {
                    listOf(move.substring(0, 2), move.substring(2, 4))
                }
                if (squares.size < 2) continue
                paint.color = if (index == 0) 0xEE20A5F8.toInt() else 0xDD7CC8FF.toInt()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = (if (index == 0) 8 else 5).dp()
                paint.strokeCap = Paint.Cap.ROUND
                paint.strokeJoin = Paint.Join.ROUND

                for (segment in 1 until squares.size) {
                    val from = squarePoint(board, squares[segment - 1])
                    val to = squarePoint(board, squares[segment])
                    canvas.drawLine(from.first, from.second, to.first, to.second, paint)
                    canvas.drawCircle(from.first, from.second, 5.dp(), paint)
                    if (segment == squares.lastIndex) {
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
                        val path = Path().apply {
                            moveTo(to.first, to.second)
                            lineTo(left.first.toFloat(), left.second.toFloat())
                            lineTo(right.first.toFloat(), right.second.toFloat())
                            close()
                        }
                        paint.style = Paint.Style.FILL
                        canvas.drawPath(path, paint)
                    }
                }
            }
        }

        private fun squarePoint(board: RectF, square: String): Pair<Float, Float> {
            val match = Regex("^([a-j])(10|[1-9])$").matchEntire(square)
                ?: return Pair(board.centerX(), board.centerY())
            val file = match.groupValues[1][0] - 'a'
            val rank = match.groupValues[2].toIntOrNull() ?: return Pair(board.centerX(), board.centerY())
            if (file !in 0 until boardSize || rank !in 1..boardSize) {
                return Pair(board.centerX(), board.centerY())
            }
            val displayCol = if (boardFlipped) boardSize - 1 - file else file
            val row = if (boardFlipped) rank - 1 else boardSize - rank
            return Pair(
                board.left + board.width() * (displayCol + .5f) / boardSize.toFloat(),
                board.top + board.height() * (row + .5f) / boardSize.toFloat()
            )
        }

        private fun Int.dp() = (this * resources.displayMetrics.density).roundToInt().toFloat()
    }
}
