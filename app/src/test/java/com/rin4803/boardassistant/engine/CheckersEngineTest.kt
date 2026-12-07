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
    fun thaiMenCannotCaptureBackward() {
        val board = emptyBoard(8)
        board[3][2] = 'w' // c5
        board[4][3] = 'b' // d4
        val moves = CheckersEngine.legalMoveNotations(board, true, "thai")
        assertFalse(moves.contains("c5-e3"))
    }

    @Test
    fun thaiFlyingKingMustLandImmediatelyBehindCapturedPiece() {
        val board = emptyBoard(8)
        board[5][2] = 'W' // c3
        board[2][5] = 'b' // f6
        val moves = CheckersEngine.legalMoveNotations(board, true, "thai")
        assertTrue(moves.contains("c3-g7"))
        assertFalse(moves.contains("c3-h8"))
    }

    @Test
    fun internationalFlyingKingMayChooseAnyEmptyLandingBeyondCapturedPiece() {
        val board = emptyBoard(10)
        board[7][2] = 'W' // c3
        board[4][5] = 'b' // f6
        val moves = CheckersEngine.legalMoveNotations(board, true, "international")
        assertTrue(moves.contains("c3-g7"))
        assertTrue(moves.contains("c3-h8"))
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
    fun internationalCaptureMustTakeTheLargestNumberOfPieces() {
        val board = emptyBoard(10)
        board[7][2] = 'w' // c3
        board[6][3] = 'b' // d4
        board[4][5] = 'b' // f6
        board[7][7] = 'w' // h3
        board[6][8] = 'b' // i4
        val moves = CheckersEngine.legalMoveNotations(board, true, "international")
        assertTrue(moves.isNotEmpty())
        assertTrue(moves.all { it.startsWith("c3-") })
        assertTrue(moves.contains("c3-e5-g7"))
        assertFalse(moves.contains("h3-j5"))
    }

    @Test
    fun internationalKingCannotPassThroughAPieceAlreadyCapturedThisTurn() {
        val board = emptyBoard(10)
        board[7][2] = 'W' // c3
        board[5][4] = 'b' // e5
        board[8][1] = 'b' // b2, behind the captured piece after the king turns back
        val moves = CheckersEngine.legalMoveNotations(board, true, "international")
        assertFalse(moves.any {
            val path = it.split("-")
            path.size > 2 && path.first() == "c3" && path.last() == "a1"
        })
    }

    @Test
    fun internationalManContinuesAsKingAfterPromotingDuringCapture() {
        val board = emptyBoard(10)
        board[2][2] = 'w' // c8
        board[1][3] = 'b' // d9
        board[1][5] = 'b' // f9
        val moves = CheckersEngine.legalMoveNotations(board, true, "international")
        assertTrue(moves.contains("c8-e10-g8"))
        val result = CheckersEngine.resultingBoardAfterMove(board, true, "international", "c8-e10-g8")
        assertTrue(result != null)
        assertTrue(result!![2][6] == 'W') // g8 remains a king after the multi-capture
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
    fun rejectsPositionsAfterOneSideHasNoPiecesLeft() {
        val board = emptyBoard(8)
        board[5][2] = 'w'
        assertFalse(CheckersEngine.isValidPosition(board, "english"))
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

    @Test
    fun thaiCaptureCanContinueAcrossSeveralJumpsAndRemovesEachCapturedPiece() {
        val board = emptyBoard(8)
        board[5][2] = 'w' // c3
        board[4][3] = 'b' // d4
        board[2][5] = 'b' // f6

        val moves = CheckersEngine.legalMoveNotations(board, true, "thai")
        assertTrue(moves.contains("c3-e5-g7"))

        val result = CheckersEngine.resultingBoardAfterMove(board, true, "thai", "c3-e5-g7")
        assertTrue(result != null)
        assertTrue(result!![1][6] == 'w')
        assertTrue(result[4][3] == '.')
        assertTrue(result[2][5] == '.')
    }

    @Test
    fun thaiManStopsItsCaptureTurnWhenPromoted() {
        val board = emptyBoard(8)
        board[2][2] = 'w' // c6
        board[1][3] = 'b' // d7
        board[1][5] = 'b' // f7, would be capturable by the newly crowned king

        val moves = CheckersEngine.legalMoveNotations(board, true, "thai")
        assertTrue(moves.contains("c6-e8"))
        assertFalse(moves.contains("c6-e8-g6"))

        val result = CheckersEngine.resultingBoardAfterMove(board, true, "thai", "c6-e8")
        assertTrue(result != null)
        assertTrue(result!![0][4] == 'W')
        assertTrue(result[1][5] == 'b')
    }

    @Test
    fun thaiDoesNotRequireChoosingTheLongestCapturePath() {
        val board = emptyBoard(8)
        board[5][0] = 'w' // a3
        board[4][1] = 'b' // b4: one capture
        board[5][7] = 'w' // h3
        board[4][6] = 'b' // g4
        board[2][4] = 'b' // e6: second capture after landing f5

        val moves = CheckersEngine.legalMoveNotations(board, true, "thai")
        assertTrue(moves.contains("a3-c5"))
        assertTrue(moves.contains("h3-f5-d7"))
    }

    private fun emptyBoard(size: Int) = Array(size) { CharArray(size) { '.' } }
}