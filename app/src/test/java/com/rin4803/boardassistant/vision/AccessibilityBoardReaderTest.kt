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
        assertEquals("chess", reading.gameModeHint)
        assertEquals("international", reading.variantHint)
        assertNull(reading.flipped)
        assertEquals('k', reading.board[0][4])
        assertEquals('P', reading.board[6][0])
    }

    @Test
    fun detectsChess960FromRookFileCastlingRightsInFen() {
        val fen = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w AHah - 0 1"
        val reading = AccessibilityBoardReader.parseNodes(
            "chess960.app",
            listOf(
                AccessibilityBoardReader.NodeData(
                    label = "Current position FEN: " + fen,
                    viewId = "position_fen",
                    square = null,
                    squareBounds = null,
                    nodeBounds = null
                )
            )
        )
        assertNotNull(reading)
        assertEquals("chess", reading!!.gameModeHint)
        assertEquals("chess960", reading.variantHint)
    }

    @Test
    fun detectsDraughtsFromRedKingLabelsWithoutKnownPackageName() {
        val nodes = ArrayList<AccessibilityBoardReader.NodeData>()
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val square = ('a'.code + col).toChar().toString() + (8 - row)
                val label = when (square) {
                    "a8" -> "Square a8 red king"
                    "h1" -> "Square h1 black king"
                    else -> "Square $square empty"
                }
                nodes += AccessibilityBoardReader.NodeData(
                    label = label,
                    viewId = "board_square_$square",
                    square = square,
                    squareBounds = null,
                    nodeBounds = null
                )
            }
        }
        val reading = AccessibilityBoardReader.parseNodes("unknown.game", nodes)
        assertNotNull(reading)
        assertEquals("checkers", reading!!.gameModeHint)
        assertEquals('W', reading.board[0][0])
        assertEquals('B', reading.board[7][7])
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
        assertEquals("chess", reading.gameModeHint)
        assertEquals("international", reading.variantHint)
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

    @Test
    fun thaiOnlyModeDoesNotAcceptChessFenAsACheckersPosition() {
        val reading = AccessibilityBoardReader.parseNodes(
            "some.game",
            listOf(
                AccessibilityBoardReader.NodeData(
                    label = "Current position FEN: rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
                    viewId = "position_fen",
                    square = null,
                    squareBounds = null,
                    nodeBounds = null
                )
            ),
            "checkers"
        )
        assertNull(reading)
    }

    @Test
    fun thaiOnlyModeDoesNotInterpretChessPieceLabelsAsCheckersPieces() {
        val nodes = (0 until 64).map { index ->
            val square = ('a'.code + index % 8).toChar().toString() + (8 - index / 8)
            AccessibilityBoardReader.NodeData(
                label = if (index == 0) "Square $square white queen" else "Square $square empty",
                viewId = "board_square_$square",
                square = square,
                squareBounds = null,
                nodeBounds = null
            )
        }
        assertNull(AccessibilityBoardReader.parseNodes("unknown.game", nodes, "checkers"))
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

    @Test
    fun readsCompleteTenByTenDraughtsBoardWithoutInventingSquares() {
        val nodes = ArrayList<AccessibilityBoardReader.NodeData>()
        for (row in 0 until 10) {
            for (col in 0 until 10) {
                val square = ('a'.code + col).toChar().toString() + (10 - row)
                val label = when (square) {
                    "a10" -> "Square $square red man"
                    "j1" -> "Square $square black crowned piece"
                    else -> "Square $square empty"
                }
                nodes += AccessibilityBoardReader.NodeData(
                    label = label,
                    viewId = "board_square_$square",
                    square = square,
                    squareBounds = null,
                    nodeBounds = null
                )
            }
        }

        val reading = AccessibilityBoardReader.parseNodes("draughts.app", nodes)
        assertNotNull(reading)
        assertTrue(reading!!.complete)
        assertEquals(10, reading.gridSize)
        assertEquals(100, reading.squaresRead)
        assertEquals('w', reading.board[0][0])
        assertEquals('B', reading.board[9][9])
        assertEquals("checkers", reading.gameModeHint)
        assertEquals("international", reading.variantHint)
    }

    @Test
    fun rejectsConflictingLabelsForTheSameSquare() {
        val nodes = listOf(
            AccessibilityBoardReader.NodeData(
                label = "Square e4 white pawn",
                viewId = "board_square_e4",
                square = "e4",
                squareBounds = null,
                nodeBounds = null
            ),
            AccessibilityBoardReader.NodeData(
                label = "Square e4 empty",
                viewId = "board_square_e4_duplicate",
                square = "e4",
                squareBounds = null,
                nodeBounds = null
            )
        )

        assertNull(AccessibilityBoardReader.parseNodes("chess.app", nodes))
    }


    @Test
    fun detectsFlippedOrientationFromActualSquareBounds() {
        val nodes = ArrayList<AccessibilityBoardReader.NodeData>()
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val square = ('a'.code + col).toChar().toString() + (8 - row)
                val displayCol = 7 - col
                val displayRow = 7 - row
                val bounds = AccessibilityBoardReader.Bounds(
                    displayCol * 100,
                    displayRow * 100,
                    (displayCol + 1) * 100,
                    (displayRow + 1) * 100
                )
                nodes += AccessibilityBoardReader.NodeData(
                    label = if (square == "a1") "Square a1 white rook" else "Square $square empty",
                    viewId = "board_square_$square",
                    square = square,
                    squareBounds = bounds,
                    nodeBounds = bounds
                )
            }
        }

        val reading = AccessibilityBoardReader.parseNodes("chess.app", nodes)
        assertNotNull(reading)
        assertTrue(reading!!.complete)
        assertTrue(reading.flipped == true)
        assertEquals(AccessibilityBoardReader.Bounds(0, 0, 800, 800), reading.boardBounds)
    }


    @Test
    fun interpretsBlackAndWhiteKingLabelsAsDraughtsKingsWhenCheckersSelected() {
        val nodes = ArrayList<AccessibilityBoardReader.NodeData>()
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                val square = ('a'.code + col).toChar().toString() + (8 - row)
                val label = when (square) {
                    "a8" -> "Square a8 black king"
                    "h1" -> "Square h1 white king"
                    else -> "Square $square empty"
                }
                nodes += AccessibilityBoardReader.NodeData(
                    label = label,
                    viewId = "board_square_$square",
                    square = square,
                    squareBounds = null,
                    nodeBounds = null
                )
            }
        }

        val reading = AccessibilityBoardReader.parseNodes("unknown.game", nodes, "checkers")
        assertNotNull(reading)
        assertTrue(reading!!.complete)
        assertEquals('B', reading.board[0][0])
        assertEquals('W', reading.board[7][7])
    }


    @Test
    fun acceptsCompletePlayableSquareOnlyCheckersAccessibilityTree() {
        val nodes = ArrayList<AccessibilityBoardReader.NodeData>()
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                if (((row + col) and 1) != 1) continue
                val square = ('a'.code + col).toChar().toString() + (8 - row)
                val label = when (square) {
                    "b6" -> "Square $square red man"
                    "c3" -> "Square $square black king"
                    else -> "Square $square empty"
                }
                nodes += AccessibilityBoardReader.NodeData(
                    label = label,
                    viewId = "board_square_$square",
                    square = square,
                    squareBounds = null,
                    nodeBounds = null
                )
            }
        }

        nodes.add(
            AccessibilityBoardReader.NodeData(
                label = "English Checkers board",
                viewId = "game_variant",
                square = null,
                squareBounds = null,
                nodeBounds = null
            )
        )
        val reading = AccessibilityBoardReader.parseNodes("checkers.app", nodes, "checkers")
        assertNotNull(reading)
        assertTrue(reading!!.complete)
        assertEquals(8, reading.gridSize)
        assertEquals(64, reading.squaresRead)
        assertEquals('w', reading.board[2][1])
        assertEquals('B', reading.board[5][2])
        assertEquals('.', reading.board[0][0])
        assertEquals("checkers", reading.gameModeHint)
        assertEquals("english", reading.variantHint)
    }

    @Test
    fun rejectsPlayableSquareOnlyBoardWhenOnePlayableSquareIsMissing() {
        val nodes = ArrayList<AccessibilityBoardReader.NodeData>()
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                if (((row + col) and 1) != 1) continue
                val square = ('a'.code + col).toChar().toString() + (8 - row)
                if (square == "b6") continue
                nodes += AccessibilityBoardReader.NodeData(
                    label = "Square $square empty",
                    viewId = "board_square_$square",
                    square = square,
                    squareBounds = null,
                    nodeBounds = null
                )
            }
        }

        assertNull(AccessibilityBoardReader.parseNodes("checkers.app", nodes, "checkers"))
    }


    @Test
    fun detectsFlippedCheckersBoardWhenA1IsNotAnExposedPlayableSquare() {
        val nodes = ArrayList<AccessibilityBoardReader.NodeData>()
        for (row in 0 until 8) {
            for (col in 0 until 8) {
                // The opposite playable parity deliberately excludes a1.
                if (((row + col) and 1) != 0) continue
                val square = ('a'.code + col).toChar().toString() + (8 - row)
                val displayCol = 7 - col
                val displayRow = 7 - row
                val bounds = AccessibilityBoardReader.Bounds(
                    displayCol * 100,
                    displayRow * 100,
                    (displayCol + 1) * 100,
                    (displayRow + 1) * 100
                )
                nodes += AccessibilityBoardReader.NodeData(
                    label = "Square $square empty",
                    viewId = "board_square_$square",
                    square = square,
                    squareBounds = bounds,
                    nodeBounds = bounds
                )
            }
        }

        val reading = AccessibilityBoardReader.parseNodes("checkers.app", nodes, "checkers")
        assertNotNull(reading)
        assertTrue(reading!!.complete)
        assertTrue(reading.flipped == true)
        assertEquals(AccessibilityBoardReader.Bounds(0, 0, 800, 800), reading.boardBounds)
    }

}
