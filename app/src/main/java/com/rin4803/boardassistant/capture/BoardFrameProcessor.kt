package com.rin4803.boardassistant.capture

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.RectF
import com.rin4803.boardassistant.engine.ChessPosition
import com.rin4803.boardassistant.engine.CheckersEngine
import com.rin4803.boardassistant.engine.EngineManager
import com.rin4803.boardassistant.engine.GameRules
import com.rin4803.boardassistant.vision.AccessibilityBoardReader
import com.rin4803.boardassistant.vision.AutoBoardDetector
import com.rin4803.boardassistant.vision.BoardAnalyzer
import com.rin4803.boardassistant.vision.ChessComPieceRecognizer
import com.rin4803.boardassistant.vision.ThaiCheckersPieceRecognizer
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
    private var lastCheckersKey: String? = null
    private var checkersRecognizer: ThaiCheckersPieceRecognizer? = null
    private var lastCheckersImageSignature: Long? = null
    private var lastCheckersImageResult: ThaiCheckersPieceRecognizer.Result? = null
    private var checkersModelError: String? = null
    private val executor = Executors.newSingleThreadExecutor()
    private var engine: EngineManager? = null
    @Volatile private var analysisSequence = 0L
    @Volatile private var closed = false

    fun process(frame: Bitmap, accessibility: AccessibilityBoardReader.Reading? = null) {
        try {
            val preferences = context.getSharedPreferences("analysis_settings", Context.MODE_PRIVATE)
            val autoDetect = GameRules.autoDetectEnabled(preferences)
            val requestedMode = GameRules.mode(preferences)
            val detectedMode = accessibility?.gameModeHint?.takeIf {
                it == GameRules.MODE_CHESS || it == GameRules.MODE_CHECKERS
            }
            val gameMode = if (autoDetect) detectedMode ?: requestedMode else requestedMode
            val options = if (gameMode == GameRules.MODE_CHECKERS) {
                GameRules.checkersVariants
            } else {
                GameRules.chessVariants
            }
            val detectedRule = if (autoDetect) {
                accessibility?.variantHint?.takeIf { id -> options.any { it.id == id } }
            } else null
            val selectedRuleId = GameRules.variantId(preferences, gameMode)
            val fallbackRuleId = if (
                autoDetect && gameMode == GameRules.MODE_CHECKERS &&
                accessibility?.gridSize == 8 && selectedRuleId == GameRules.CHECKERS_INTERNATIONAL
            ) GameRules.CHECKERS_THAI else selectedRuleId
            val ruleId = detectedRule
                ?: if (autoDetect && gameMode == GameRules.MODE_CHECKERS && accessibility?.gridSize == 10) {
                    GameRules.CHECKERS_INTERNATIONAL
                } else {
                    fallbackRuleId
                }
            val rule = options.firstOrNull { it.id == ruleId } ?: GameRules.selectedOption(preferences, gameMode)
            val ruleToken = analysisToken(preferences, gameMode, ruleId)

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
                lastCheckersKey = null
                lastCheckersImageSignature = null
                lastCheckersImageResult = null
                checkersModelError = null
                analysisSequence++
                whiteToMove = true
                lastRuleToken = ruleToken
            }

            val now = android.os.SystemClock.elapsedRealtime()
            val accessibilityForGame = accessibility?.takeIf {
                it.complete && it.gridSize == rule.boardSize && it.sourcePackage.isNotBlank()
            }
            val accessibleBounds = accessibilityForGame?.boardBounds
            if (accessibleBounds != null && accessibleBounds.isUsable) {
                // Accessibility bounds are already in screen pixels, the same coordinate
                // space used by AccessibilityService.takeScreenshot().
                detectedRect = RectF(
                    accessibleBounds.left.toFloat(),
                    accessibleBounds.top.toFloat(),
                    accessibleBounds.right.toFloat(),
                    accessibleBounds.bottom.toFloat()
                )
                detectedGrid = accessibilityForGame.gridSize
                detectedConfidence = accessibilityForGame.confidence
                lastDetectAt = now
            } else if (now - lastDetectAt > 3000L || detectedRect == null) {
                val detection = AutoBoardDetector.detect(frame, rule.boardSize)
                if (detection != null) {
                    detectedRect = detection.rect
                    detectedGrid = detection.gridSize
                    detectedConfidence = detection.confidence
                } else {
                    // Never keep drawing/analysing an old board rectangle after the board disappears.
                    detectedRect = null
                    detectedConfidence = 0f
                    detectedGrid = rule.boardSize
                    lastSignature = null
                    stableFrames = 0
                    previousPieces = null
                    analysisSequence++
                    lastFen = null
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

            // Prefer a complete semantic position from Accessibility. Fall back to the
            // Chess.com pixel templates only when the active game does not expose one.
            val accessibilityCheckers = accessibilityForGame?.takeIf {
                gameMode == GameRules.MODE_CHECKERS &&
                    it.gridSize == rule.boardSize &&
                    it.board.size == rule.boardSize &&
                    it.board.all { row -> row.size == rule.boardSize } &&
                    CheckersEngine.isValidPosition(it.board, ruleId) &&
                    (it.variantHint == null || it.variantHint == GameRules.CHECKERS_THAI)
            }
            val accessibilityChess = accessibilityForGame?.takeIf {
                GameRules.supportsCurrentAnalysis(preferences) &&
                    it.gridSize == 8 && it.board.size == 8 && it.board.all { row -> row.size == 8 }
            }
            val accessibilityPosition = accessibilityChess?.let {
                ChessPosition(
                    it.board,
                    it.whiteToMove ?: whiteToMove,
                    it.castling,
                    it.enPassant,
                    it.halfmove,
                    it.fullmove
                )
            }?.takeIf { it.isStructurallyValid() }

            val canAnalyse = GameRules.supportsCurrentAnalysis(preferences) &&
                rect != null && detectedGrid == 8 && (stableFrames >= 3 || accessibilityPosition != null)
            val pieceResult = when {
                !canAnalyse -> null
                accessibilityPosition != null -> ChessComPieceRecognizer.Result(
                    accessibilityPosition.board,
                    accessibilityChess?.confidence ?: 0.96f,
                    0,
                    true
                )
                else -> (recognizer ?: ChessComPieceRecognizer(context).also { recognizer = it })
                    .recognize(
                        frame,
                        rect!!.left.toInt(), rect.top.toInt(),
                        rect.right.toInt(), rect.bottom.toInt()
                    )
            }
            val checkersImageResult = if (
                gameMode == GameRules.MODE_CHECKERS &&
                accessibilityCheckers == null &&
                rect != null && detectedGrid == 8 && stableFrames >= 3
            ) {
                val frameSignature = signature
                if (frameSignature != null &&
                    frameSignature == lastCheckersImageSignature &&
                    lastCheckersImageResult != null
                ) {
                    lastCheckersImageResult
                } else {
                    val result = runCatching {
                        (checkersRecognizer
                            ?: ThaiCheckersPieceRecognizer(context).also { checkersRecognizer = it }
                        ).recognize(
                            frame,
                            rect.left.toInt(), rect.top.toInt(),
                            rect.right.toInt(), rect.bottom.toInt()
                        )
                    }.onFailure { checkersModelError = it.message ?: it.javaClass.simpleName }
                        .getOrNull()
                    if (result != null) checkersModelError = null
                    lastCheckersImageSignature = frameSignature
                    lastCheckersImageResult = result
                    result
                }
            } else {
                if (signature != lastCheckersImageSignature) {
                    lastCheckersImageSignature = null
                    lastCheckersImageResult = null
                }
                null
            }
            val imageCheckersPosition = checkersImageResult?.takeIf {
                it.complete && CheckersEngine.isValidPosition(it.board, ruleId)
            }
            val checkersPosition = accessibilityCheckers ?: imageCheckersPosition

            val chessPieces = pieceResult?.board?.joinToString("/") { String(it) }
            val pieces = (checkersPosition?.board ?: checkersImageResult?.board ?: pieceResult?.board)
                ?.joinToString("/") { String(it) }
            val piecesConfidence = accessibilityCheckers?.confidence
                ?: checkersImageResult?.confidence ?: pieceResult?.confidence ?: 0f
            val unknownSquares = when {
                checkersPosition != null -> 0
                checkersImageResult != null -> checkersImageResult.unknownSquares
                else -> pieceResult?.unknownSquares ?: rule.boardSize * rule.boardSize
            }
            var fen = ""

            var positionValid = false
            if (pieceResult?.complete == true && chessPieces != null) {
                if (previousPieces == null) {
                    playerIsWhite = resolvePlayerSide(
                        pieceResult.board,
                        preferences,
                        accessibilityChess?.takeIf { it.boardBounds != null }?.flipped
                    )
                    whiteToMove = resolveSideToMove(
                        preferences,
                        accessibilityChess?.whiteToMove ?: playerIsWhite
                    )
                } else if (accessibilityChess?.whiteToMove != null) {
                    whiteToMove = accessibilityChess.whiteToMove
                } else if (previousPieces != pieces) {
                    whiteToMove = !whiteToMove
                }
                val position = if (accessibilityPosition != null) {
                    ChessPosition(
                        pieceResult.board,
                        whiteToMove,
                        accessibilityPosition.castling,
                        accessibilityPosition.enPassant,
                        accessibilityPosition.halfmove,
                        accessibilityPosition.fullmove
                    )
                } else {
                    ChessPosition(pieceResult.board, whiteToMove)
                }
                positionValid = position.isStructurallyValid()
                if (positionValid) {
                    previousPieces = pieces
                    fen = position.fen()
                    val onlyOurSide = preferences.getBoolean("our_side_only", true)
                    val ourTurn = whiteToMove == playerIsWhite
                    if (fen != lastFen) {
                        lastFen = fen
                        val requestSequence = ++analysisSequence
                        if (!onlyOurSide || ourTurn) {
                            val copy = ChessPosition(
                                pieceResult.board.map { it.copyOf() }.toTypedArray(),
                                whiteToMove,
                                position.castling,
                                position.enPassant,
                                position.halfmove,
                                position.fullmove
                            )
                            val boardRect = RectF(rect!!.left, rect.top, rect.right, rect.bottom)
                            executor.execute {
                                val lines = runCatching {
                                    (engine ?: EngineManager(context).also { engine = it }).analyse(copy)
                                }.getOrDefault(emptyList())
                                val currentPrefs = context.getSharedPreferences("analysis_settings", Context.MODE_PRIVATE)
                                val currentGameMode = GameRules.mode(currentPrefs)
                                val currentRuleId = GameRules.variantId(currentPrefs, currentGameMode)
                                val stillSameRule = analysisToken(currentPrefs, currentGameMode, currentRuleId) == ruleToken
                                if (!closed && requestSequence == analysisSequence && stillSameRule) {
                                    context.sendBroadcast(
                                        Intent(ACTION_ANALYSIS).setPackage(context.packageName)
                                            .putStringArrayListExtra("moves", ArrayList(lines.map { it.move }))
                                            .putStringArrayListExtra("scores", ArrayList(lines.map { (it.scoreCp ?: 0).toString() }))
                                            .putExtra("fen", copy.fen())
                                            .putExtra("positionKey", copy.fen())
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
                } else {
                    previousPieces = null
                    analysisSequence++
                    lastFen = null
                }
            } else {
                if (accessibilityCheckers == null) {
                    analysisSequence++
                    lastCheckersKey = null
                }
                lastFen = null
            }

            val piecesComplete = checkersPosition != null ||
                (pieceResult?.complete == true && positionValid)
            val checkersPlayerRed = checkersPosition?.let { position ->
                if (accessibilityCheckers != null) {
                    when (preferences.getString("player_side", "auto")) {
                        "white" -> true
                        "black" -> false
                        else -> accessibilityCheckers.flipped?.not() ?: true
                    }
                } else {
                    resolveCheckersPlayerSide(position.board, preferences)
                }
            }
            if (checkersPlayerRed != null) playerIsWhite = checkersPlayerRed
            val checkersRedToMove = checkersPosition?.let {
                accessibilityCheckers?.whiteToMove
                    ?: resolveSideToMove(preferences, checkersPlayerRed ?: true)
            }
            val checkersPositionKey = if (checkersPosition != null) {
                "checkers:$ruleId:$checkersRedToMove:${pieces.orEmpty()}"
            } else ""
            if (checkersPosition != null && rect != null &&
                checkersPositionKey.isNotBlank() && checkersPositionKey != lastCheckersKey
            ) {
                lastCheckersKey = checkersPositionKey
                val playerRed = checkersPlayerRed ?: true
                val onlyOurSide = preferences.getBoolean("our_side_only", true)
                val requestSequence = ++analysisSequence
                if (!onlyOurSide || checkersRedToMove == playerRed) {
                    val boardCopy = checkersPosition.board.map { it.copyOf() }.toTypedArray()
                    val boardRect = RectF(rect)
                    executor.execute {
                        val lines = runCatching {
                            CheckersEngine.analyse(
                                boardCopy,
                                checkersRedToMove ?: true,
                                ruleId,
                                preferences.getInt("depth", 6),
                                if (preferences.getBoolean("top3", false)) 3 else 1
                            )
                        }.getOrDefault(emptyList())
                        val currentPrefs = context.getSharedPreferences("analysis_settings", Context.MODE_PRIVATE)
                        val currentMode = GameRules.mode(currentPrefs)
                        val currentRule = GameRules.variantId(currentPrefs, currentMode)
                        val stillSameSettings = analysisToken(currentPrefs, currentMode, currentRule) == ruleToken
                        if (!closed && requestSequence == analysisSequence && stillSameSettings) {
                            context.sendBroadcast(
                                Intent(ACTION_ANALYSIS).setPackage(context.packageName)
                                    .putStringArrayListExtra("moves", ArrayList(lines.map { it.move }))
                                    .putStringArrayListExtra("scores", ArrayList(lines.map { it.score.toString() }))
                                    .putExtra("fen", "")
                                    .putExtra("positionKey", checkersPositionKey)
                                    .putExtra("gameMode", gameMode)
                                    .putExtra("ruleId", ruleId)
                                    .putExtra("ruleLabel", rule.title)
                                    .putExtra("left", boardRect.left)
                                    .putExtra("top", boardRect.top)
                                    .putExtra("right", boardRect.right)
                                    .putExtra("bottom", boardRect.bottom)
                                    .putExtra("boardFlipped", accessibilityCheckers?.flipped == true)
                            )
                        }
                    }
                }
            } else if (checkersPosition == null || rect == null) {
                if (accessibilityCheckers != null && rect == null) analysisSequence++
                lastCheckersKey = null
            }

            val analysisStatus = when {
                gameMode == GameRules.MODE_CHECKERS && checkersPosition != null ->
                    if (rect == null) {
                        "อ่านหมากฮอสครบแล้ว แต่ยังหาพิกัดกระดานบนหน้าจอไม่พบ"
                    } else if (accessibilityCheckers != null) {
                        "อ่านหมากฮอสจาก Accessibility ครบ 64 ช่อง • กำลังวิเคราะห์ตาเดิน"
                    } else {
                        "อ่านหมากฮอสจากโมเดลภาพครบ 64 ช่อง • กำลังวิเคราะห์ตาเดิน"
                    }
                gameMode == GameRules.MODE_CHECKERS && checkersModelError != null ->
                    "โหลดโมเดลอ่านภาพหมากฮอสไม่สำเร็จ: $checkersModelError"
                gameMode == GameRules.MODE_CHECKERS && checkersImageResult != null && !checkersImageResult.complete ->
                    "อ่านภาพหมากฮอสได้บางส่วน • ยังไม่มั่นใจ ${checkersImageResult.unknownSquares}/64 ช่อง"
                gameMode == GameRules.MODE_CHECKERS && rect == null ->
                    "กำลังค้นหากระดานหมากฮอสไทย 8×8"
                !GameRules.supportsCurrentAnalysis(preferences) -> GameRules.analysisAvailability(preferences)
                accessibilityPosition != null && rect == null ->
                    "อ่านตำแหน่งหมากจาก Accessibility ได้ครบ แต่ยังหาพิกัดกระดานบนหน้าจอไม่พบ จึงยังวาดลูกศรไม่ได้"
                rect == null -> if (autoDetect) "กำลังค้นหากระดานและตรวจจับเกมอัตโนมัติ" else "กำลังค้นหากระดานหมากรุกสากล"
                pieceResult == null -> "พบกระดานแล้ว • กำลังรอภาพนิ่งเพื่ออ่านตัวหมาก"
                !pieceResult.complete -> "พบกระดาน • ยังอ่านตัวหมากไม่ครบ ${pieceResult.unknownSquares}/64 ช่อง"
                !positionValid -> "อ่านภาพได้ แต่ตำแหน่งหมากไม่สมเหตุผล • รออ่านใหม่"
                else -> if (accessibilityPosition != null) {
                    "อ่านตัวหมากจาก Accessibility และตรวจสอบตำแหน่งแล้ว • กำลังวิเคราะห์"
                } else {
                    "อ่านตัวหมากจากภาพและตรวจสอบตำแหน่งแล้ว • กำลังวิเคราะห์"
                }
            }

            context.sendBroadcast(
                Intent(ACTION_BOARD).setPackage(context.packageName)
                    .putExtra("size", boardResult?.size ?: accessibilityForGame?.gridSize ?: 0)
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
                    .putExtra("positionKey", if (checkersPosition != null) checkersPositionKey else fen)
                    .putExtra("sideToMove", if (accessibilityCheckers != null) {
                        if (checkersRedToMove == true) "red" else "black"
                    } else if (whiteToMove) "white" else "black")
                    .putExtra("playerSide", if (playerIsWhite) "white" else "black")
                    .putExtra("piecesConfidence", piecesConfidence)
                    .putExtra("piecesComplete", piecesComplete)
                    .putExtra("unknownSquares", unknownSquares)
                    .putExtra("gameMode", gameMode)
                    .putExtra("ruleId", ruleId)
                    .putExtra("ruleLabel", rule.title)
                    .putExtra("readerSource", when {
                        accessibilityCheckers != null -> accessibilityCheckers.source
                        imageCheckersPosition != null -> "tflite-square-model"
                        accessibilityPosition != null -> accessibilityChess?.source.orEmpty()
                        else -> "screenshot-template"
                    })
                    .putExtra("readerPackage", when {
                        accessibilityCheckers != null -> accessibilityCheckers.sourcePackage
                        accessibilityPosition != null -> accessibilityChess?.sourcePackage.orEmpty()
                        else -> ""
                    })
                    .putExtra("boardFlipped", when {
                        accessibilityCheckers != null -> accessibilityCheckers.flipped == true
                        else -> accessibilityPosition != null && accessibilityChess?.flipped == true
                    })
                    .putExtra("analysisStatus", analysisStatus)
            )
        } finally {
            frame.recycle()
        }
    }

    private fun analysisToken(
        preferences: android.content.SharedPreferences,
        gameMode: String,
        ruleId: String
    ): String = listOf(
        gameMode,
        ruleId,
        preferences.getString("player_side", "auto"),
        preferences.getString("side_to_move", "auto"),
        preferences.getInt("depth", 6),
        preferences.getBoolean("top3", false),
        preferences.getBoolean("our_side_only", true),
        GameRules.autoDetectEnabled(preferences)
    ).joinToString("/")

    private fun resolveSideToMove(
        preferences: android.content.SharedPreferences,
        defaultSide: Boolean
    ): Boolean = when (preferences.getString("side_to_move", "auto")) {
        "white" -> true
        "black" -> false
        else -> defaultSide
    }

    private fun resolvePlayerSide(
        board: Array<CharArray>,
        preferences: android.content.SharedPreferences,
        boardFlipped: Boolean? = null
    ): Boolean {
        val pref = preferences.getString("player_side", "auto")
        if (pref == "white") return true
        if (pref == "black") return false
        // When semantic square bounds are available, board orientation is a better
        // auto-side hint than assuming that the player is always White.
        if (boardFlipped != null) return !boardFlipped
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

    private fun resolveCheckersPlayerSide(
        board: Array<CharArray>,
        preferences: android.content.SharedPreferences
    ): Boolean {
        when (preferences.getString("player_side", "auto")) {
            "white", "red" -> return true
            "black" -> return false
        }
        var redAtBottom = 0
        var blackAtBottom = 0
        for (row in 6..7) for (piece in board[row]) {
            if (piece == 'w' || piece == 'W') redAtBottom++
            if (piece == 'b' || piece == 'B') blackAtBottom++
        }
        return redAtBottom >= blackAtBottom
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
        closed = true
        analysisSequence++
        executor.shutdownNow()
        engine?.close()
        checkersRecognizer?.close()
        checkersRecognizer = null
    }

    companion object {
        const val ACTION_BOARD = "com.rin4803.boardassistant.BOARD_RESULT"
        const val ACTION_ANALYSIS = "com.rin4803.boardassistant.ANALYSIS_RESULT"
    }
}
