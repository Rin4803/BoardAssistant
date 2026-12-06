package com.rin4803.boardassistant.engine

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CheckersEngineTest {
    @Test
    fun englishMenCaptureOnlyForward() {
        val board = emptyBoard(8)
        board[3][2] = 'w' // c5
        board[4][3] = 'b' // d4, behind the red man
        val moves = CheckersEngine.legalMoveNotations(board, true, "english")
        assertFalse(moves.contains("c5-e3"))
    }

    @Test
    fun internationalMenCanCaptureBackward() {
        val board = emptyBoard(10)
        board[3][2] = 'w' // c7
        board[4][3] = 'b' // d6
        val moves = CheckersEngine.legalMoveNotations(board, true, "international")
        assertTrue(moves.contains("c7-e5"))
    }

    @Test
    fun mandatoryCaptureRemovesQuietMoves() {
        val board = emptyBoard(8)
        board[5][2] = 'w' // c3
        board[4][3] = 'b' // d4
        board[5][6] = 'w' // g3, has quiet moves
        val moves = CheckersEngine.legalMoveNotations(board, true, "english")
        assertTrue(moves.isNotEmpty())
        assertTrue(moves.all { it.startsWith("c3-") })
        assertTrue(moves.contains("c3-e5"))
    }

    @Test
    fun thaiKingsCanFlyAcrossMultipleEmptySquares() {
        val board = emptyBoard(8)
        board[5][2] = 'W' // c3
        val moves = CheckersEngine.legalMoveNotations(board, true, "thai")
        assertTrue(moves.contains("c3-f6"))
    }

    @Test
    fun englishKingsMoveOnlyOneDiagonalSquare() {
        val board = emptyBoard(8)
        board[5][2] = 'W' // c3
        val moves = CheckersEngine.legalMoveNotations(board, true, "english")
        assertTrue(moves.contains("c3-d4"))
        assertFalse(moves.contains("c3-f6"))
    }

    @Test
    fun internationalBoardMustBeTenByTen() {
        val board = emptyBoard(8)
        board[5][2] = 'w'
        assertTrue(CheckersEngine.analyse(board, true, "international", 4).isEmpty())
    }

    @Test
    fun rejectsTooManyPiecesForTheSelectedVariant() {
        val board = emptyBoard(8)
        for (row in 0 until 3) for (col in 0 until 8) {
            if (((row + col) and 1) == 1) board[row][col] = 'b'
        }
        for (row in 5 until 8) for (col in 0 until 8) {
            if (((row + col) and 1) == 1) board[row][col] = 'w'
        }
        board[4][1] = 'w'
        assertFalse(CheckersEngine.isValidPosition(board, "thai"))
    }

    @Test
    fun analysisReturnsACompleteCoordinatePath() {
        val board = emptyBoard(8)
        board[5][2] = 'w'
        board[2][5] = 'b'
        val lines = CheckersEngine.analyse(board, true, "english", 4, 3, maxNodes = 20_000)
        assertTrue(lines.isNotEmpty())
        assertTrue(lines.first().move.matches(Regex("[a-h][1-8]-[a-h][1-8](?:-[a-h][1-8])*")))
    }

    private fun emptyBoard(size: Int) = Array(size) { CharArray(size) { '.' } }
}