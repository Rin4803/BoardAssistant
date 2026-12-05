package com.rin4803.boardassistant.capture

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.RectF
import com.rin4803.boardassistant.engine.ChessPosition
import com.rin4803.boardassistant.engine.EngineManager
import com.rin4803.boardassistant.engine.GameRules
import com.rin4803.boardassistant.vision.AutoBoardDetector
import com.rin4803.boardassistant.vision.BoardAnalyzer
import com.rin4803.boardassistant.vision.ChessComPieceRecognizer
import java.util.concurrent.Executors

/** Shared frame pipeline used by Accessibility screenshots and MediaProjection fallback. */
class BoardFrameProcessor(private val context: Context) {
    private var detectedRect: RectF? = null
    private var detectedGrid = 8
    private var detectedConfidence = 0f
    private var lastDetectAt = 0L
    private var lastSignature: Long? = null
    private var stableFrames = 0
    private var recognizer: ChessComPieceRecognizer? = null
    private var previousPieces: String? = null
    private var whiteToMove = true
    private var playerIsWhite = true
    private var lastFen: String? = null
    private var lastRuleToken: String? = null
    private val executor = Executors.newSingleThreadExecutor()
    private var engine: EngineManager? = null

    fun process(frame: Bitmap) {
        try {
            val preferences = context.getSharedPreferences("analysis_settings", Context.MODE_PRIVATE)
            val gameMode = GameRules.mode(preferences)
            val ruleId = GameRules.variantId(preferences, gameMode)
            val rule = GameRules.selectedOption(preferences, gameMode)
            val ruleToken = "$gameMode/$ruleId"

            // Re-detect immediately after the user changes game type or board dimensions.
            if (lastRuleToken != ruleToken) {
                detectedRect = null
                detectedGrid = rule.boardSize
                detectedConfidence = 0f
                lastDetectAt = 0L
                lastSignature = null
                stableFrames = 0
                previousPieces = null
                lastFen = null
                whiteToMove = true
                recognizer = null
                lastRuleToken = ruleToken
            }

            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastDetectAt > 3000L || detectedRect == null) {
                AutoBoardDetector.detect(frame, rule.boardSize)?.let {
                    detectedRect = it.rect
                    detectedGrid = it.gridSize
                    detectedConfidence = it.confidence
                }
                lastDetectAt = now
            }

            val rect = detectedRect
            val boardResult = if (rect != null && detectedGrid == rule.boardSize) {
                BoardAnalyzer.analyze(
                    frame,
                    rect.left.toInt(), rect.top.toInt(),
                    rect.right.toInt(), rect.bottom.toInt(),
                    detectedGrid
                )
            } else {
                null
            }

            val signature = rect?.let { signature(frame, it, detectedGrid) }
            stableFrames = if (signature != null && signature == lastSignature) stableFrames + 1 else 1
            lastSignature = signature

            // Only standard international chess currently has a compatible piece recognizer + engine.
            val canAnalyse = GameRules.supportsCurrentAnalysis(preferences) &&
                rect != null && detectedGrid == 8 && stableFrames >= 2
            val recognizerInstance = if (canAnalyse) {
                recognizer ?: ChessComPieceRecognizer(context).also { recognizer = it }
            } else {
                null
            }
            val pieceResult = recognizerInstance?.recognize(
                frame,
                rect!!.left.toInt(), rect.top.toInt(),
                rect.right.toInt(), rect.bottom.toInt()
            )
            val pieces = pieceResult?.board?.joinToString("/") { String(it) }
            var fen = ""

            if (pieceResult?.complete == true && pieces != null) {
                if (previousPieces == null) {
                    playerIsWhite = resolvePlayerSide(pieceResult.board, preferences)
                    whiteToMove = playerIsWhite
                } else if (previousPieces != pieces) {
                    whiteToMove = !whiteToMove
                }
                previousPieces = pieces

                val position = ChessPosition(pieceResult.board, whiteToMove)
                fen = position.fen()
                val onlyOurSide = preferences.getBoolean("our_side_only", true)
                val ourTurn = whiteToMove == playerIsWhite

                if (fen != lastFen) {
                    lastFen = fen
                    if (!onlyOurSide || ourTurn) {
                        val copy = ChessPosition(
                            pieceResult.board.map { it.copyOf() }.toTypedArray(),
                            whiteToMove
                        )
                        val boardRect = rect ?: RectF()
                        executor.execute {
                            val lines = (engine ?: EngineManager(context).also { engine = it }).analyse(copy)
                            val moves = ArrayList(lines.map { it.move })
                            val scores = ArrayList(lines.map { (it.scoreCp ?: 0).toString() })
                            context.sendBroadcast(
                                Intent(ACTION_ANALYSIS).setPackage(context.packageName)
                                    .putStringArrayListExtra("moves", moves)
                                    .putStringArrayListExtra("scores", scores)
                                    .putExtra("fen", copy.fen())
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
            }

            val analysisStatus = when {
                !GameRules.supportsCurrentAnalysis(preferences) -> GameRules.analysisAvailability(preferences)
                rect == null -> "กำลังค้นหากระดานหมากรุกสากล"
                pieceResult == null -> "พบกระดานแล้ว • กำลังรอภาพนิ่งเพื่ออ่านตัวหมาก"
                !pieceResult.complete -> "พบกระดาน • ยังอ่านตัวหมากไม่ครบ ${pieceResult.unknownSquares}/64 ช่อง"
                else -> "อ่านตัวหมากครบ • พร้อมส่งตำแหน่งให้ Stockfish"
            }

            context.sendBroadcast(
                Intent(ACTION_BOARD).setPackage(context.packageName)
                    .putExtra("size", boardResult?.size ?: 0)
                    .putExtra("confidence", boardResult?.confidence ?: 0f)
                    .putExtra("detectionConfidence", detectedConfidence)
                    .putExtra("stableFrames", stableFrames)
                    .putExtra("left", rect?.left ?: -1f)
                    .putExtra("top", rect?.top ?: -1f)
                    .putExtra("right", rect?.right ?: -1f)
                    .putExtra("bottom", rect?.bottom ?: -1f)
                    .putExtra("grid", boardResult?.cells?.flatten()?.joinToString(",") ?: "ยังไม่พบกระดาน")
                    .putExtra("pieces", pieces ?: "")
                    .putExtra("fen", fen)
                    .putExtra("sideToMove", if (whiteToMove) "white" else "black")
                    .putExtra("playerSide", if (playerIsWhite) "white" else "black")
                    .putExtra("piecesConfidence", pieceResult?.confidence ?: 0f)
                    .putExtra("piecesComplete", pieceResult?.complete == true)
                    .putExtra("unknownSquares", pieceResult?.unknownSquares ?: rule.boardSize * rule.boardSize)
                    .putExtra("gameMode", gameMode)
                    .putExtra("ruleId", ruleId)
                    .putExtra("ruleLabel", rule.title)
                    .putExtra("analysisStatus", analysisStatus)
            )
        } finally {
            frame.recycle()
        }
    }

    private fun resolvePlayerSide(
        board: Array<CharArray>,
        preferences: android.content.SharedPreferences
    ): Boolean {
        val pref = preferences.getString("player_side", "auto")
        if (pref == "white") return true
        if (pref == "black") return false
        var white = 0
        var black = 0
        for (row in 6..7) {
            for (piece in board[row]) {
                if (piece.isUpperCase()) white++
                if (piece.isLowerCase()) black++
            }
        }
        return if (white + black > 0) white >= black else true
    }

    private fun signature(bitmap: Bitmap, rect: RectF, grid: Int): Long {
        var hash = 1125899906842597L
        val l = rect.left.toInt().coerceIn(0, bitmap.width - 1)
        val t = rect.top.toInt().coerceIn(0, bitmap.height - 1)
        val r = rect.right.toInt().coerceIn(l + 1, bitmap.width)
        val b = rect.bottom.toInt().coerceIn(t + 1, bitmap.height)
        val sampleGrid = grid.coerceIn(2, 10)
        for (row in 0 until sampleGrid) for (col in 0 until sampleGrid) {
            val x = l + ((col + .5f) * (r - l) / sampleGrid).toInt()
            val y = t + ((row + .5f) * (b - t) / sampleGrid).toInt()
            hash = hash * 31 + bitmap.getPixel(
                x.coerceIn(0, bitmap.width - 1),
                y.coerceIn(0, bitmap.height - 1)
            )
        }
        return hash
    }

    fun close() {
        executor.shutdownNow()
        engine?.close()
    }

    companion object {
        const val ACTION_BOARD = "com.rin4803.boardassistant.BOARD_RESULT"
        const val ACTION_ANALYSIS = "com.rin4803.boardassistant.ANALYSIS_RESULT"
    }
}
