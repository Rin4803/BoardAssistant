package com.rin4803.boardassistant.engine

/** Thai Makhos rules: 8x8, forward-only men, compulsory captures, flying kings. */
object ThaiCheckersEngine {
    const val EMPTY = '.'
    const val RED_MAN = 'r'
    const val RED_KING = 'R'
    const val BLACK_MAN = 'b'
    const val BLACK_KING = 'B'

    enum class Side { RED, BLACK; fun other() = if (this == RED) BLACK else RED }
    data class Square(val row: Int, val col: Int)
    data class Move(val path: List<Square>, val captured: List<Square>) {
        val isCapture: Boolean get() = captured.isNotEmpty()
        val notation: String get() = path.joinToString("") { s ->
            ('a'.code + s.col).toChar().toString() + ('8'.code - s.row).toChar()
        }
    }
    data class AnalysisLine(val move: String, val scoreCp: Int)
    private data class CaptureOption(val victim: Square, val landing: Square)

    private const val WIN_SCORE = 100_000
    private const val INF = 1_000_000
    private val diagonal = arrayOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)

    fun isValidPosition(board: Array<CharArray>): Boolean {
        if (board.size != 8 || board.any { it.size != 8 }) return false
        var parity: Int? = null
        var red = 0
        var black = 0
        for (row in 0 until 8) for (col in 0 until 8) {
            val piece = board[row][col]
            if (piece == EMPTY) continue
            if (piece != RED_MAN && piece != RED_KING && piece != BLACK_MAN && piece != BLACK_KING) return false
            val squareParity = (row + col) and 1
            if (parity == null) parity = squareParity
            if (parity != squareParity) return false
            if (isRed(piece)) red++ else black++
        }
        return red + black > 0 && red <= 8 && black <= 8
    }

    /** redForward is -1 when red begins at the bottom of the displayed board, +1 when rotated. */
    fun legalMoves(board: Array<CharArray>, side: Side, redForward: Int = -1): List<Move> {
        if (board.size != 8 || board.any { it.size != 8 }) return emptyList()
        val forward = if (side == Side.RED) redForward else -redForward
        val captures = ArrayList<Move>()
        for (row in 0 until 8) for (col in 0 until 8) {
            val piece = board[row][col]
            if (!belongsTo(piece, side)) continue
            val start = Square(row, col)
            collectCaptureSequences(
                board, start, piece, side, forward, redForward,
                mutableListOf(start), linkedSetOf(), captures
            )
        }
        if (captures.isNotEmpty()) return captures.distinctBy { it.notation }

        val quiet = ArrayList<Move>()
        for (row in 0 until 8) for (col in 0 until 8) {
            val piece = board[row][col]
            if (!belongsTo(piece, side)) continue
            val start = Square(row, col)
            if (isKing(piece)) {
                for ((dr, dc) in diagonal) {
                    var r = row + dr
                    var c = col + dc
                    while (inside(r, c) && board[r][c] == EMPTY) {
                        quiet += Move(listOf(start, Square(r, c)), emptyList())
                        r += dr
                        c += dc
                    }
                }
            } else {
                for (dc in intArrayOf(-1, 1)) {
                    val r = row + forward
                    val c = col + dc
                    if (inside(r, c) && board[r][c] == EMPTY) {
                        quiet += Move(listOf(start, Square(r, c)), emptyList())
                    }
                }
            }
        }
        return quiet
    }

    fun apply(board: Array<CharArray>, move: Move, redForward: Int = -1): Array<CharArray> {
        require(board.size == 8 && board.all { it.size == 8 }) { "Thai checkers requires an 8x8 board" }
        require(move.path.size >= 2) { "Move must contain a start and landing square" }
        val result = Array(8) { board[it].copyOf() }
        val start = move.path.first()
        val end = move.path.last()
        require(inside(start.row, start.col) && inside(end.row, end.col)) { "Move outside board" }
        val piece = result[start.row][start.col]
        require(piece != EMPTY) { "No piece on move start square" }
        result[start.row][start.col] = EMPTY
        move.captured.forEach { result[it.row][it.col] = EMPTY }
        val promotes = (piece == RED_MAN && end.row == if (redForward < 0) 0 else 7) ||
            (piece == BLACK_MAN && end.row == if (redForward < 0) 7 else 0)
        result[end.row][end.col] = when {
            promotes && piece == RED_MAN -> RED_KING
            promotes && piece == BLACK_MAN -> BLACK_KING
            else -> piece
        }
        return result
    }

    fun analyse(
        board: Array<CharArray>,
        redToMove: Boolean,
        depth: Int = 5,
        redForward: Int = -1,
        maxLines: Int = 3
    ): List<AnalysisLine> {
        val side = if (redToMove) Side.RED else Side.BLACK
        val moves = legalMoves(board, side, redForward)
        if (moves.isEmpty()) return emptyList()
        val searchDepth = depth.coerceIn(1, 8)
        return moves.map { move ->
            val score = -negamax(
                apply(board, move, redForward), side.other(), searchDepth - 1,
                -INF, INF, redForward, 1
            )
            AnalysisLine(move.notation, score)
        }.sortedByDescending { it.scoreCp }.take(maxLines.coerceIn(1, 8))
    }

    private fun collectCaptureSequences(
        board: Array<CharArray>,
        current: Square,
        piece: Char,
        side: Side,
        forward: Int,
        redForward: Int,
        path: MutableList<Square>,
        captured: LinkedHashSet<Square>,
        output: MutableList<Move>
    ) {
        val options = captureOptions(board, current, piece, side, forward, captured, path)
        val promoted = !isKing(piece) &&
            ((piece == RED_MAN && current.row == if (redForward < 0) 0 else 7) ||
             (piece == BLACK_MAN && current.row == if (redForward < 0) 7 else 0))
        if (options.isEmpty() || promoted) {
            if (captured.isNotEmpty()) output += Move(path.toList(), captured.toList())
            return
        }
        for (option in options) {
            val landing = option.landing
            if (path.contains(landing)) continue
            board[current.row][current.col] = EMPTY
            board[landing.row][landing.col] = piece
            captured += option.victim
            path += landing
            collectCaptureSequences(
                board, landing, piece, side, forward, redForward, path, captured, output
            )
            path.removeAt(path.lastIndex)
            captured.remove(option.victim)
            board[landing.row][landing.col] = EMPTY
            board[current.row][current.col] = piece
        }
    }

    private fun captureOptions(
        board: Array<CharArray>,
        from: Square,
        piece: Char,
        side: Side,
        forward: Int,
        captured: Set<Square>,
        path: List<Square>
    ): List<CaptureOption> {
        val options = ArrayList<CaptureOption>()
        val directions = if (isKing(piece)) diagonal else arrayOf(forward to -1, forward to 1)
        for ((dr, dc) in directions) {
            var r = from.row + dr
            var c = from.col + dc
            if (!isKing(piece)) {
                val victim = Square(r, c)
                val landing = Square(r + dr, c + dc)
                if (inside(victim.row, victim.col) && inside(landing.row, landing.col) &&
                    belongsTo(board[victim.row][victim.col], side.other()) &&
                    victim !in captured && board[landing.row][landing.col] == EMPTY && landing !in path
                ) options += CaptureOption(victim, landing)
                continue
            }
            // A Thai flying king lands on the first square immediately behind the victim.
            while (inside(r, c) && board[r][c] == EMPTY) {
                r += dr
                c += dc
            }
            if (!inside(r, c)) continue
            val victim = Square(r, c)
            if (victim in captured || !belongsTo(board[r][c], side.other())) continue
            val landing = Square(r + dr, c + dc)
            if (inside(landing.row, landing.col) && board[landing.row][landing.col] == EMPTY && landing !in path) {
                options += CaptureOption(victim, landing)
            }
        }
        return options
    }

    private fun negamax(
        board: Array<CharArray>, side: Side, depth: Int,
        alphaIn: Int, beta: Int, redForward: Int, ply: Int
    ): Int {
        if (depth <= 0) return evaluate(board, side, redForward)
        val moves = legalMoves(board, side, redForward)
        if (moves.isEmpty()) return -WIN_SCORE + ply
        var alpha = alphaIn
        var best = -INF
        for (move in moves) {
            val score = -negamax(
                apply(board, move, redForward), side.other(), depth - 1,
                -beta, -alpha, redForward, ply + 1
            )
            if (score > best) best = score
            if (score > alpha) alpha = score
            if (alpha >= beta) break
        }
        return best
    }

    private fun evaluate(board: Array<CharArray>, perspective: Side, redForward: Int): Int {
        var redScore = 0
        for (row in 0 until 8) for (col in 0 until 8) {
            val piece = board[row][col]
            if (piece == EMPTY) continue
            val value = if (isKing(piece)) 320 else 100
            val advancement = when (piece) {
                RED_MAN -> (if (redForward < 0) 6 - row else row - 1).coerceAtLeast(0) * 3
                BLACK_MAN -> (if (redForward < 0) row - 1 else 6 - row).coerceAtLeast(0) * 3
                else -> 0
            }
            val center = (3 - kotlin.math.abs(3 - col)).coerceAtLeast(0) * 2
            val signed = value + advancement + center
            redScore += if (isRed(piece)) signed else -signed
        }
        return if (perspective == Side.RED) redScore else -redScore
    }

    private fun belongsTo(piece: Char, side: Side): Boolean =
        piece != EMPTY && if (side == Side.RED) isRed(piece) else !isRed(piece)
    private fun isRed(piece: Char) = piece == RED_MAN || piece == RED_KING
    private fun isKing(piece: Char) = piece == RED_KING || piece == BLACK_KING
    private fun inside(row: Int, col: Int) = row in 0..7 && col in 0..7
}
