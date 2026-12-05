package com.rin4803.boardassistant.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChessPositionValidationTest {
    private fun initialBoard(): Array<CharArray> = arrayOf(
        "rnbqkbnr".toCharArray(),
        "pppppppp".toCharArray(),
        "........".toCharArray(),
        "........".toCharArray(),
        "........".toCharArray(),
        "........".toCharArray(),
        "PPPPPPPP".toCharArray(),
        "RNBQKBNR".toCharArray()
    )

    @Test fun acceptsStandardInitialPosition() {
        assertTrue(ChessPosition(initialBoard()).isStructurallyValid())
    }

    @Test fun rejectsMissingKing() {
        val board = initialBoard()
        board[0][4] = '.'
        assertFalse(ChessPosition(board).isStructurallyValid())
    }

    @Test fun rejectsTooManyPieces() {
        val board = initialBoard()
        board[3][3] = 'Q'
        assertFalse(ChessPosition(board).isStructurallyValid())
    }

    @Test fun rejectsPawnOnPromotionRank() {
        val board = initialBoard()
        board[0][0] = 'P'
        assertFalse(ChessPosition(board).isStructurallyValid())
    }

    @Test fun rejectsAdjacentKings() {
        val board = Array(8) { CharArray(8) { '.' } }
        board[3][3] = 'K'
        board[4][4] = 'k'
        assertFalse(ChessPosition(board).isStructurallyValid())
    }
}
