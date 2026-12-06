package com.rin4803.boardassistant.engine

import kotlin.math.abs
import kotlin.math.max

/**
 * Offline draughts search for Thai, English/American and International checkers.
 * Rows are top-to-bottom; red/white men move toward row 0 and black men toward the
 * last row. Captures are generated as complete multi-jump turns.
 */
object CheckersEngine {
    data class Line(val move: String, val score: Int, val captured: Int)

    private data class Move(
        val path: List<Int>,
        val capturedSquares: Set<Int>,
        val promoted: Boolean = false
    ) {
        val captured: Int get() = capturedSquares.size
        fun notation(size: Int): String = path.joinToString("-") { squareName(it, size) }
    }

    private data class SearchState(
        var nodes: Int = 0,
        val maxNodes: Int,
        val deadlineNanos: Long
    ) {
        fun exhausted(): Boolean = nodes >= maxNodes || System.nanoTime() >= deadlineNanos
    }

    fun analyse(
        board: Array<CharArray>,
        redToMove: Boolean,
        variant: String,
        depth: Int,
        topMoves: Int = 1,
        maxNodes: Int = 120_000,
        timeLimitMs: Long = 1_500
    ): List<Line> {
        val size = board.size
        if (size !in 8..10 || board.any { it.size != size }) return emptyList()
        if (!isValidPosition(board, variant)) return emptyList()
        val expectedSize = if (variant == "international") 10 else 8
        if (size != expectedSize) return emptyList()

        val state = SearchState(
            maxNodes = maxNodes.coerceAtLeast(1),
            deadlineNanos = System.nanoTime() + timeLimitMs.coerceAtLeast(50) * 1_000_000L
        )
        val rootMoves = legalMoves(board, redToMove, variant)
        if (rootMoves.isEmpty()) return emptyList()

        val ranked = ArrayList<Line>(rootMoves.size)
        for (move in rootMoves) {
            val child = applyMove(board, move)
            val score = -search(
                child, !redToMove, variant, depth.coerceIn(1, 18) - 1,
                -MATE_SCORE, MATE_SCORE, 1, state
            )
            ranked += Line(move.notation(size), score, move.captured)
            if (state.exhausted()) break
        }
        return ranked.sortedByDescending { it.score }.take(topMoves.coerceIn(1, 3))
    }

    fun isValidPosition(board: Array<CharArray>, variant: String): Boolean {
        val expectedSize = if (variant == "international") 10 else 8
        if (board.size != expectedSize || board.any { it.size != expectedSize }) return false
        var redCount = 0
        var blackCount = 0
        for (row in board.indices) for (col in board[row].indices) {
            val piece = board[row][col]
            when (piece) {
                '.', 'w', 'W', 'b', 'B' -> Unit
                else -> return false
            }
            when (piece) {
                'w', 'W' -> {
                    redCount++
                    if (piece == 'w' && row == 0) return false
                }
                'b', 'B' -> {
                    blackCount++
                    if (piece == 'b' && row == expectedSize - 1) return false
                }
            }
        }
        val maximum = when (variant) {
            "thai" -> 8
            "english" -> 12
            "international" -> 20
            else -> return false
        }
        return redCount in 1..maximum && blackCount in 1..maximum
    }

    internal fun legalMoveNotations(board: Array<CharArray>, redToMove: Boolean, variant: String): List<String> =
        legalMoves(board, redToMove, variant).map { it.notation(board.size) }

    internal fun resultingBoardAfterMove(
        board: Array<CharArray>,
        redToMove: Boolean,
        variant: String,
        notation: String
    ): Array<CharArray>? {
        val move = legalMoves(board, redToMove, variant).firstOrNull { it.notation(board.size) == notation }
            ?: return null
        return applyMove(board, move)
    }

    private fun search(
        board: Array<CharArray>,
        redToMove: Boolean,
        variant: String,
        depth: Int,
        alphaStart: Int,
        beta: Int,
        ply: Int,
        state: SearchState
    ): Int {
        state.nodes++
        if (depth <= 0 || state.exhausted()) return evaluate(board, redToMove)
        val moves = legalMoves(board, redToMove, variant)
        if (moves.isEmpty()) return -MATE_SCORE + ply

        var alpha = alphaStart
        var best = -MATE_SCORE
        for (move in moves.sortedByDescending { it.captured }) {
            val score = -search(
                applyMove(board, move), !redToMove, variant, depth - 1,
                -beta, -alpha, ply + 1, state
            )
            if (score > best) best = score
            if (score > alpha) alpha = score
            if (alpha >= beta || state.exhausted()) break
        }
        return best
    }

    private fun legalMoves(board: Array<CharArray>, redToMove: Boolean, variant: String): List<Move> {
        val size = board.size
        val captures = ArrayList<Move>()
        for (row in 0 until size) for (col in 0 until size) {
            val piece = board[row][col]
            if (!belongsTo(piece, redToMove)) continue
            collectCaptures(board, row, col, piece, row * size + col, emptyList(), emptySet(), false, variant, captures)
        }
        if (captures.isNotEmpty()) {
            return if (variant == "international") {
                val maximum = captures.maxOf { it.captured }
                captures.filter { it.captured == maximum }
            } else captures
        }

        val result = ArrayList<Move>()
        for (row in 0 until size) for (col in 0 until size) {
            val piece = board[row][col]
            if (!belongsTo(piece, redToMove)) continue
            val king = piece == 'W' || piece == 'B'
            val directions = if (king) ALL_DIRECTIONS else forwardDirections(redToMove)
            for ((dr, dc) in directions) {
                var r = row + dr
                var c = col + dc
                while (inside(r, c, size) && board[r][c] == '.') {
                    result += Move(listOf(row * size + col, r * size + c), emptySet())
                    if (!king || !isFlyingKing(variant)) break
                    r += dr
                    c += dc
                }
            }
        }
        return result
    }

    private fun collectCaptures(
        board: Array<CharArray>,
        row: Int,
        col: Int,
        piece: Char,
        start: Int,
        path: List<Int>,
        captured: Set<Int>,
        promotedAlready: Boolean,
        variant: String,
        output: MutableList<Move>
    ) {
        val size = board.size
        val king = piece == 'W' || piece == 'B'
        val directions = when {
            king -> ALL_DIRECTIONS
            variant == "international" -> ALL_DIRECTIONS
            else -> forwardDirections(piece == 'w')
        }
        var extended = false

        for ((dr, dc) in directions) {
            if (king && isFlyingKing(variant)) {
                var r = row + dr
                var c = col + dc
                while (inside(r, c, size) && board[r][c] == '.') {
                    r += dr
                    c += dc
                }
                if (!inside(r, c, size) || !isOpponent(board[r][c], piece) || r * size + c in captured) continue
                val capturedIndex = r * size + c
                r += dr
                c += dc
                val landingRows = if (variant == "thai") {
                    if (inside(r, c, size) && board[r][c] == '.') listOf(r to c) else emptyList()
                } else {
                    val possible = ArrayList<Pair<Int, Int>>()
                    var landingRow = r
                    var landingCol = c
                    while (inside(landingRow, landingCol, size) && board[landingRow][landingCol] == '.') {
                        possible += landingRow to landingCol
                        landingRow += dr
                        landingCol += dc
                    }
                    possible
                }
                for ((landingRow, landingCol) in landingRows) {
                    val landing = landingRow * size + landingCol
                    val nextBoard = copyBoard(board)
                    nextBoard[row][col] = '.'
                    if (variant == "thai") nextBoard[capturedIndex / size][capturedIndex % size] = '.'
                    nextBoard[landingRow][landingCol] = piece
                    val nextCaptured = captured + capturedIndex
                    val nextPath = path + landing
                    val continuations = ArrayList<Move>()
                    collectCaptures(nextBoard, landingRow, landingCol, piece, start, nextPath, nextCaptured, promotedAlready, variant, continuations)
                    if (continuations.isEmpty()) {
                        output += Move(listOf(start) + nextPath, nextCaptured, promotedAlready)
                    } else {
                        output += continuations
                    }
                    extended = true
                }
            } else {
                val middleRow = row + dr
                val middleCol = col + dc
                val landingRow = row + dr * 2
                val landingCol = col + dc * 2
                if (!inside(landingRow, landingCol, size) || !inside(middleRow, middleCol, size)) continue
                val capturedIndex = middleRow * size + middleCol
                if (!isOpponent(board[middleRow][middleCol], piece) ||
                    board[landingRow][landingCol] != '.' || capturedIndex in captured
                ) continue

                val landing = landingRow * size + landingCol
                val nextBoard = copyBoard(board)
                nextBoard[row][col] = '.'
                if (variant == "thai") nextBoard[middleRow][middleCol] = '.'
                val promotes = isPromotion(piece, landingRow, size)
                val movedPiece = if (promotes) promote(piece) else piece
                nextBoard[landingRow][landingCol] = movedPiece
                val nextCaptured = captured + capturedIndex
                val nextPath = path + landing
                val mustStopAtPromotion = promotes && variant != "international"
                val continuations = ArrayList<Move>()
                if (!mustStopAtPromotion) {
                    collectCaptures(nextBoard, landingRow, landingCol, movedPiece, start, nextPath, nextCaptured, promotedAlready || promotes, variant, continuations)
                }
                if (continuations.isEmpty()) {
                    output += Move(listOf(start) + nextPath, nextCaptured, promotedAlready || promotes)
                } else {
                    output += continuations
                }
                extended = true
            }
        }

        if (!extended && captured.isNotEmpty() && path.isNotEmpty()) {
            output += Move(listOf(start) + path, captured, promotedAlready)
        }
    }

    private fun applyMove(board: Array<CharArray>, move: Move): Array<CharArray> {
        val result = copyBoard(board)
        val size = board.size
        val start = move.path.first()
        var piece = result[start / size][start % size]
        result[start / size][start % size] = '.'
        for (captured in move.capturedSquares) {
            result[captured / size][captured % size] = '.'
        }
        val final = move.path.last()
        val finalRow = final / size
        val finalCol = final % size
        if (move.promoted || isPromotion(piece, finalRow, size)) piece = promote(piece)
        result[finalRow][finalCol] = piece
        return result
    }

    private fun evaluate(board: Array<CharArray>, redToMove: Boolean): Int {
        var score = 0
        val size = board.size
        for (row in 0 until size) for (col in 0 until size) {
            val piece = board[row][col]
            if (piece == '.') continue
            val red = piece == 'w' || piece == 'W'
            val king = piece == 'W' || piece == 'B'
            val material = if (king) 185 else 100
            val advancement = if (king) 0 else if (red) (size - 1 - row) * 3 else row * 3
            val center = (size - abs(size - 1 - 2 * col)) + (size - abs(size - 1 - 2 * row))
            val value = material + advancement + center
            score += if (red == redToMove) value else -value
        }
        return score
    }

    private fun copyBoard(board: Array<CharArray>) = Array(board.size) { board[it].copyOf() }
    private fun belongsTo(piece: Char, red: Boolean) =
        if (red) piece == 'w' || piece == 'W' else piece == 'b' || piece == 'B'
    private fun isOpponent(piece: Char, own: Char) =
        piece != '.' && !belongsTo(piece, own == 'w' || own == 'W')
    private fun promote(piece: Char) = when (piece) { 'w' -> 'W'; 'b' -> 'B'; else -> piece }
    private fun isPromotion(piece: Char, row: Int, size: Int) =
        (piece == 'w' && row == 0) || (piece == 'b' && row == size - 1)
    private fun inside(row: Int, col: Int, size: Int) = row in 0 until size && col in 0 until size
    private fun forwardDirections(red: Boolean) = if (red) RED_FORWARD else BLACK_FORWARD
    private fun isFlyingKing(variant: String) = variant == "thai" || variant == "international"

    private fun squareName(index: Int, size: Int): String {
        val row = index / size
        val col = index % size
        return ('a'.code + col).toChar().toString() + (size - row).toString()
    }

    private const val MATE_SCORE = 100_000
    private val RED_FORWARD = listOf(-1 to -1, -1 to 1)
    private val BLACK_FORWARD = listOf(1 to -1, 1 to 1)
    private val ALL_DIRECTIONS = listOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
}