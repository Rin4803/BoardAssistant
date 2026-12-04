package com.rin4803.boardassistant.engine

/** Board model used by the offline analyser. Uppercase pieces are White, lowercase Black. */
data class ChessPosition(val board: Array<CharArray>, val whiteToMove: Boolean = true, val castling: String = "-", val enPassant: String = "-", val halfmove: Int = 0, val fullmove: Int = 1) {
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
