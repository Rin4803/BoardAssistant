package com.rin4803.boardassistant.vision

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityBoardReaderTest {
    @Test
    fun parsesFullFenAndRetainsSideAndCastlingRights() {
        val fen = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR b KQkq e3 4 12"
        val reading = AccessibilityBoardReader.parseNodes(
            "org.lichess.mobileapp",
            listOf(
                AccessibilityBoardReader.NodeData(
                    label = "Current position FEN: " + fen,
                    viewId = "game_position_fen",
                    square = null,
                    squareBounds = null,
                    nodeBounds = null
                )
            )
        )

        assertNotNull(reading)
        assertTrue(reading!!.complete)
        assertEquals(8, reading.gridSize)
        assertEquals(false, reading.whiteToMove)
        assertEquals("KQkq", reading.castling)
        assertEquals("e3", reading.enPassant)
        assertEquals(4, reading.halfmove)
        assertEquals(12, reading.fullmove)
        assertEquals('k', reading.board[0][4])
        assertEquals('P', reading.board[6][0])
    }

    @Test
    fun acceptsOnlyACompleteSetOfLabeledSquares() {
        val nodes = ArrayList<AccessibilityBoardReader.NodeData>()
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val square = ('a'.code + col).toChar().toString() + (8 - row)
                val piece = startingPiece(row, col)
                val label = if (piece == null) {
                    "Square " + square + " empty"
                } else {
                    "Square " + square + " " + piece
                }
                nodes += AccessibilityBoardReader.NodeData(
                    label = label,
                    viewId = "board_square_" + square,
                    square = square,
                    squareBounds = null,
                    nodeBounds = null
                )
            }
        }

        val reading = AccessibilityBoardReader.parseNodes("com.jetstartgames.chess", nodes)
        assertNotNull(reading)
        assertTrue(reading!!.complete)
        assertEquals(64, reading.squaresRead)
        assertEquals('r', reading.board[0][0])
        assertEquals('k', reading.board[0][4])
        assertEquals('P', reading.board[6][3])
        assertEquals('K', reading.board[7][4])
        assertEquals('.', reading.board[4][4])
    }

    @Test
    fun rejectsPartialAccessibilityBoardInsteadOfInventingEmptySquares() {
        val nodes = (0 until 12).map { index ->
            val square = ('a'.code + index % 8).toChar().toString() + (8 - index / 8)
            AccessibilityBoardReader.NodeData(
                label = "Square " + square + " empty",
                viewId = "square_" + square,
                square = square,
                squareBounds = null,
                nodeBounds = null
            )
        }

        assertNull(AccessibilityBoardReader.parseNodes("unknown.game", nodes))
    }

    private fun startingPiece(row: Int, col: Int): String? {
        val backRank = arrayOf("rook", "knight", "bishop", "queen", "king", "bishop", "knight", "rook")
        return when (row) {
            0 -> "black " + backRank[col]
            1 -> "black pawn"
            6 -> "white pawn"
            7 -> "white " + backRank[col]
            else -> null
        }
    }
}
