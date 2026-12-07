package com.rin4803.boardassistant.capture

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.RectF
import com.rin4803.boardassistant.engine.GameRules
import com.rin4803.boardassistant.engine.ThaiCheckersEngine
import com.rin4803.boardassistant.vision.AutoBoardDetector
import com.rin4803.boardassistant.vision.BoardAnalyzer
import com.rin4803.boardassistant.vision.ThaiCheckersPieceRecognizer
import java.util.concurrent.Executors

/** Shared screenshot pipeline. This build is dedicated to Thai Makhos (8x8 draughts). */
class BoardFrameProcessor(private val context: Context) {
    private var detectedRect: RectF? = null
    private var detectedConfidence = 0f
    private var lastDetectAt = 0L
    private var lastSignature: Long? = null
    private var stableFrames = 0
    private var recognizer: ThaiCheckersPieceRecognizer? = null
    private var previousPieces: String? = null
    private var redToMove = true
    private var playerIsRed = true
    private var lastAnalysisKey: String? = null
    private var lastRuleToken: String? = null
    private var modelError: String? = null
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var analysisSequence = 0L
    @Volatile private var closed = false

    fun process(frame: Bitmap) {
        try {
            processFrame(frame)
        } catch (error: Exception) {
            analysisSequence++
            sendStatus("ระบบอ่านกระดานผิดพลาด: " + (error.message ?: error.javaClass.simpleName))
        } finally {
            frame.recycle()
        }
    }

    private fun processFrame(frame: Bitmap) {
        val preferences = context.getSharedPreferences("analysis_settings", Context.MODE_PRIVATE)
        val rule = GameRules.thaiCheckers
        val ruleToken = "checkers/thai/" +
            preferences.getString("player_side", "auto") + "/" +
            preferences.getString("side_to_move", "auto") + "/" +
            preferences.getInt("depth", 5)

        if (lastRuleToken != ruleToken) {
            detectedRect = null
            detectedConfidence = 0f
            lastDetectAt = 0L
            lastSignature = null
            stableFrames = 0
            previousPieces = null
            lastAnalysisKey = null
            analysisSequence++
            redToMove = true
            playerIsRed = true
            lastRuleToken = ruleToken
        }

        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastDetectAt > 3000L || detectedRect == null) {
            val detection = AutoBoardDetector.detect(frame, 8)
            detectedRect = detection?.takeIf { it.gridSize == 8 }?.rect
            detectedConfidence = if (detectedRect != null) detection?.confidence ?: 0f else 0f
            if (detectedRect == null) {
                lastSignature = null
                stableFrames = 0
                previousPieces = null
                lastAnalysisKey = null
                analysisSequence++
            }
            lastDetectAt = now
        }

        val rect = detectedRect
        val boardResult = rect?.let {
            BoardAnalyzer.analyze(
                frame, it.left.toInt(), it.top.toInt(),
                it.right.toInt(), it.bottom.toInt(), 8
            )
        }
        val signature = rect?.let { signature(frame, it) }
        stableFrames = if (signature != null && signature == lastSignature) stableFrames + 1 else 1
        lastSignature = signature

        var pieceResult: ThaiCheckersPieceRecognizer.Result? = null
        if (rect != null && stableFrames >= 3) {
            pieceResult = try {
                val activeRecognizer = recognizer
                    ?: ThaiCheckersPieceRecognizer(context).also { recognizer = it }
                modelError = null
                activeRecognizer.recognize(
                    frame, rect.left.toInt(), rect.top.toInt(),
                    rect.right.toInt(), rect.bottom.toInt()
                )
            } catch (error: Exception) {
                modelError = error.message ?: error.javaClass.simpleName
                null
            }
        }

        val pieces = pieceResult?.board?.joinToString("/") { String(it) }
        val validPosition = pieceResult?.let {
            it.complete && ThaiCheckersEngine.isValidPosition(it.board)
        } == true

        if (validPosition && pieces != null) {
            val board = pieceResult!!.board
            if (previousPieces == null) {
                playerIsRed = resolvePlayerSide(board, preferences)
                redToMove = resolveSideToMove(preferences, playerIsRed)
            } else if (previousPieces != pieces) {
                redToMove = !redToMove
            }
            previousPieces = pieces
            val redForward = inferRedForward(board)
            val analysisRedToMove = redToMove
            val positionKey = pieces + "/" + (if (analysisRedToMove) "red" else "black") + "/" + redForward
            if (positionKey != lastAnalysisKey) {
                lastAnalysisKey = positionKey
                val requestSequence = ++analysisSequence
                val onlyOurSide = preferences.getBoolean("our_side_only", true)
                val ourTurn = analysisRedToMove == playerIsRed
                if (!onlyOurSide || ourTurn) {
                    val positionCopy = Array(8) { board[it].copyOf() }
                    val depth = preferences.getInt("depth", 5).coerceIn(1, 8)
                    val lineCount = if (preferences.getBoolean("top3", false)) 3 else 1
                    val boardRect = RectF(rect!!.left, rect.top, rect.right, rect.bottom)
                    executor.execute {
                        val lines = runCatching {
                            ThaiCheckersEngine.analyse(
                                positionCopy, analysisRedToMove, depth, redForward, lineCount
                            )
                        }.getOrDefault(emptyList())
                        val currentPreferences = context.getSharedPreferences(
                            "analysis_settings", Context.MODE_PRIVATE
                        )
                        val stillSameRule = GameRules.mode(currentPreferences) == GameRules.MODE_CHECKERS &&
                            GameRules.variantId(currentPreferences) == GameRules.CHECKERS_THAI
                        if (!closed && requestSequence == analysisSequence && stillSameRule) {
                            context.sendBroadcast(
                                Intent(ACTION_ANALYSIS).setPackage(context.packageName)
                                    .putStringArrayListExtra("moves", ArrayList(lines.map { it.move }))
                                    .putStringArrayListExtra("scores", ArrayList(lines.map { it.scoreCp.toString() }))
                                    .putExtra("position", positionKey)
                                    .putExtra("gameMode", GameRules.MODE_CHECKERS)
                                    .putExtra("ruleId", GameRules.CHECKERS_THAI)
                                    .putExtra("ruleLabel", rule.title)
                                    .putExtra("left", boardRect.left)
                                    .putExtra("top", boardRect.top)
                                    .putExtra("right", boardRect.right)
                                    .putExtra("bottom", boardRect.bottom)
                            )
                        }
                    }
                } else {
                    analysisSequence++
                }
            }
        } else {
            analysisSequence++
            lastAnalysisKey = null
        }

        val currentSide = if (redToMove) ThaiCheckersEngine.Side.RED else ThaiCheckersEngine.Side.BLACK
        val analysisStatus = when {
            rect == null -> "กำลังค้นหากระดานหมากฮอสไทย 8×8"
            modelError != null -> "โหลดโมเดลอ่านหมากฮอสไม่สำเร็จ: $modelError"
            stableFrames < 3 -> "พบกระดานหมากฮอสแล้ว • กำลังรอภาพนิ่ง"
            pieceResult == null -> "พบกระดานแล้ว • ยังเริ่มโมเดลอ่านตัวหมากไม่ได้"
            !pieceResult.complete -> "อ่านกระดานแล้วบางส่วน • ยังไม่มั่นใจ " +
                pieceResult.unknownSquares + "/64 ช่อง"
            !validPosition -> "อ่านตัวหมากได้ แต่ตำแหน่งไม่ตรงรูปแบบหมากฮอสไทย • รออ่านใหม่"
            ThaiCheckersEngine.legalMoves(pieceResult.board, currentSide, inferRedForward(pieceResult.board)).isEmpty() ->
                "อ่านครบแล้ว • ฝั่งที่ถึงตาไม่มีตาเดิน"
            else -> "อ่านตัวหมากครบแล้ว • กำลังคำนวณตาเดินหมากฮอสไทย"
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
                .putExtra("position", pieces ?: "")
                .putExtra("sideToMove", if (redToMove) "red" else "black")
                .putExtra("playerSide", if (playerIsRed) "red" else "black")
                .putExtra("piecesConfidence", pieceResult?.confidence ?: 0f)
                .putExtra("piecesComplete", validPosition)
                .putExtra("unknownSquares", if (validPosition) 0 else pieceResult?.unknownSquares ?: 64)
                .putExtra("gameMode", GameRules.MODE_CHECKERS)
                .putExtra("ruleId", GameRules.CHECKERS_THAI)
                .putExtra("ruleLabel", rule.title)
                .putExtra("analysisStatus", analysisStatus)
        )
    }

    private fun resolveSideToMove(
        preferences: android.content.SharedPreferences,
        defaultRed: Boolean
    ): Boolean = when (preferences.getString("side_to_move", "auto")) {
        "red", "white" -> true
        "black" -> false
        else -> defaultRed
    }

    private fun resolvePlayerSide(
        board: Array<CharArray>,
        preferences: android.content.SharedPreferences
    ): Boolean {
        when (preferences.getString("player_side", "auto")) {
            "red", "white" -> return true
            "black" -> return false
        }
        var redBottom = 0
        var blackBottom = 0
        for (row in 4..7) for (piece in board[row]) {
            if (piece == 'r' || piece == 'R') redBottom++
            if (piece == 'b' || piece == 'B') blackBottom++
        }
        return redBottom >= blackBottom
    }

    private fun inferRedForward(board: Array<CharArray>): Int {
        var redBottom = 0
        var redTop = 0
        var blackBottom = 0
        var blackTop = 0
        for (row in 0 until 8) for (piece in board[row]) {
            when (piece) {
                'r' -> if (row >= 4) redBottom++ else redTop++
                'b' -> if (row >= 4) blackBottom++ else blackTop++
            }
        }
        val redAtBottom = redBottom + blackTop
        val redAtTop = redTop + blackBottom
        return when {
            redAtBottom > redAtTop -> -1
            redAtTop > redAtBottom -> 1
            else -> -1
        }
    }

    private fun signature(bitmap: Bitmap, rect: RectF): Long {
        var hash = 1125899906842597L
        val left = rect.left.toInt().coerceIn(0, bitmap.width - 1)
        val top = rect.top.toInt().coerceIn(0, bitmap.height - 1)
        val right = rect.right.toInt().coerceIn(left + 1, bitmap.width)
        val bottom = rect.bottom.toInt().coerceIn(top + 1, bitmap.height)
        for (row in 0 until 8) for (col in 0 until 8) {
            val x = left + ((col + 0.5f) * (right - left) / 8).toInt()
            val y = top + ((row + 0.5f) * (bottom - top) / 8).toInt()
            hash = hash * 31 + bitmap.getPixel(
                x.coerceIn(0, bitmap.width - 1), y.coerceIn(0, bitmap.height - 1)
            )
        }
        return hash
    }

    private fun sendStatus(status: String) {
        context.sendBroadcast(
            Intent(ACTION_BOARD).setPackage(context.packageName)
                .putExtra("size", 0)
                .putExtra("piecesComplete", false)
                .putExtra("unknownSquares", 64)
                .putExtra("gameMode", GameRules.MODE_CHECKERS)
                .putExtra("ruleId", GameRules.CHECKERS_THAI)
                .putExtra("ruleLabel", GameRules.thaiCheckers.title)
                .putExtra("analysisStatus", status)
        )
    }

    fun close() {
        closed = true
        analysisSequence++
        executor.shutdownNow()
        recognizer?.close()
        recognizer = null
    }

    companion object {
        const val ACTION_BOARD = "com.rin4803.boardassistant.BOARD_RESULT"
        const val ACTION_ANALYSIS = "com.rin4803.boardassistant.ANALYSIS_RESULT"
    }
}
