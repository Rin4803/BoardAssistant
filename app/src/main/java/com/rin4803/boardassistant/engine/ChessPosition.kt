package com.rin4803.boardassistant.engine

/** Board model used by the offline analyser. Uppercase pieces are White, lowercase Black. */
data class ChessPosition(val board: Array<CharArray>, val whiteToMove: Boolean = true, val castling: String = "-", val enPassant: String = "-", val halfmove: Int = 0, val fullmove: Int = 1) {
    /** Reject incomplete or impossible template reads before they reach Stockfish. */
    fun isStructurallyValid(): Boolean {
        if (board.size != 8 || board.any { it.size != 8 }) return false
        val allowed = setOf('K', 'Q', 'R', 'B', 'N', 'P', 'k', 'q', 'r', 'b', 'n', 'p', '.')
        if (board.any { row -> row.any { it !in allowed } }) return false

        var whiteKings = 0
        var blackKings = 0
        var whitePieces = 0
        var blackPieces = 0
        var whitePawns = 0
        var blackPawns = 0
        for (row in 0 until 8) for (col in 0 until 8) {
            val piece = board[row][col]
            when (piece) {
                'K' -> { whiteKings++; whitePieces++ }
                'k' -> { blackKings++; blackPieces++ }
                'P' -> { whitePawns++; whitePieces++ }
                'p' -> { blackPawns++; blackPieces++ }
                in 'A'..'Z' -> whitePieces++
                in 'a'..'z' -> blackPieces++
            }
            if ((row == 0 || row == 7) && (piece == 'P' || piece == 'p')) return false
        }
        if (whiteKings != 1 || blackKings != 1) return false
        if (whitePieces > 16 || blackPieces > 16 || whitePawns > 8 || blackPawns > 8) return false

        val whiteKing = locate('K') ?: return false
        val blackKing = locate('k') ?: return false
        return kotlin.math.abs(whiteKing.first - blackKing.first) > 1 ||
            kotlin.math.abs(whiteKing.second - blackKing.second) > 1
    }

    private fun locate(piece: Char): Pair<Int, Int>? {
        for (row in board.indices) for (col in board[row].indices) {
            if (board[row][col] == piece) return row to col
        }
        return null
    }

    fun fen(): String {
        val ranks = (0..7).joinToString("/") { r ->
            val row = StringBuilder(); var empty = 0
            for (c in 0..7) { val p = board[r][c]; if (p == '.') empty++ else { if (empty > 0) { row.append(empty); empty = 0 }; row.append(p) } }
            if (empty > 0) row.append(empty); row.toString()
        }
        return "$ranks ${if (whiteToMove) "w" else "b"} $castling $enPassant $halfmove $fullmove"
    }
    companion object { fun empty() = ChessPosition(Array(8) { CharArray(8) { '.' } }) }
}

data class EngineLine(val rank: Int, val move: String, val scoreCp: Int?, val mate: Int?, val pv: List<String>)
