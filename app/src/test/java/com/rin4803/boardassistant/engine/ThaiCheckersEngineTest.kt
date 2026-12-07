package com.rin4803.boardassistant.engine

import org.junit.Assert.*
import org.junit.Test

class ThaiCheckersEngineTest {
    private fun board() = Array(8) { CharArray(8) { '.' } }

    @Test fun compulsoryCaptureRemovesQuietMoves() {
        val position = board().apply {
            this[5][0] = 'r'
            this[4][1] = 'b'
            this[5][4] = 'r'
        }
        val moves = ThaiCheckersEngine.legalMoves(position, ThaiCheckersEngine.Side.RED)
        assertTrue(moves.isNotEmpty())
        assertTrue(moves.all { it.isCapture })
        assertEquals(listOf(ThaiCheckersEngine.Square(3, 2)), moves.single().path.drop(1))
    }

    @Test fun menCannotMoveOrCaptureBackward() {
        val position = board().apply {
            this[3][2] = 'r'
            this[4][3] = 'b'
        }
        val moves = ThaiCheckersEngine.legalMoves(position, ThaiCheckersEngine.Side.RED)
        assertTrue(moves.none { it.isCapture })
        assertTrue(moves.all { it.path.last().row < 3 })
    }

    @Test fun multipleCapturesStayInOneMove() {
        val position = board().apply {
            this[6][1] = 'r'
            this[5][2] = 'b'
            this[3][4] = 'b'
        }
        val moves = ThaiCheckersEngine.legalMoves(position, ThaiCheckersEngine.Side.RED)
        assertEquals(1, moves.size)
        assertEquals(2, moves.single().captured.size)
        assertEquals("b2d4f6", moves.single().notation)
        val next = ThaiCheckersEngine.apply(position, moves.single())
        assertEquals('r', next[2][5])
        assertEquals('.', next[5][2])
        assertEquals('.', next[3][4])
    }

    @Test fun reachingPromotionRowDuringCaptureEndsTheTurn() {
        val position = board().apply {
            this[2][1] = 'r'
            this[1][2] = 'b'
            this[1][4] = 'b'
        }
        val moves = ThaiCheckersEngine.legalMoves(position, ThaiCheckersEngine.Side.RED)
        assertEquals(1, moves.size)
        assertEquals("b6d8", moves.single().notation)
        val next = ThaiCheckersEngine.apply(position, moves.single())
        assertEquals('R', next[0][3])
        assertEquals('b', next[1][4])
    }

    @Test fun flyingKingCapturesFromDistanceButLandsImmediatelyBehind() {
        val position = board().apply {
            this[6][1] = 'R'
            this[3][4] = 'b'
        }
        val capture = ThaiCheckersEngine.legalMoves(position, ThaiCheckersEngine.Side.RED).single()
        assertEquals("b2f6", capture.notation)
        assertEquals(1, capture.captured.size)
    }

    @Test fun positionMustUseOnePlayableSquareColorAndAtMostEightPerSide() {
        val valid = board().apply { this[7][0] = 'r'; this[0][7] = 'b' }
        assertTrue(ThaiCheckersEngine.isValidPosition(valid))
        valid[0][0] = 'b'
        assertFalse(ThaiCheckersEngine.isValidPosition(valid))
    }
}
