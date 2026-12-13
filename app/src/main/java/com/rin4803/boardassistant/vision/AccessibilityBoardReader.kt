package com.rin4803.boardassistant.vision

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

/**
 * Reads semantic board data exposed by a game's Android Accessibility tree.
 *
 * It deliberately requires a complete set of labelled squares (or a complete FEN).
 * A partial read is not promoted to a position; the screenshot reader remains the
 * fallback for games that expose a canvas or hide their board semantics.
 */
object AccessibilityBoardReader {
    data class Bounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        val width: Int get() = right - left
        val height: Int get() = bottom - top
        val isUsable: Boolean get() = width > 0 && height > 0

        fun union(other: Bounds): Bounds = Bounds(
            minOf(left, other.left),
            minOf(top, other.top),
            maxOf(right, other.right),
            maxOf(bottom, other.bottom)
        )
    }

    data class Reading(
        val board: Array<CharArray>,
        val gridSize: Int,
        val whiteToMove: Boolean?,
        val boardBounds: Bounds?,
        val confidence: Float,
        val complete: Boolean,
        val sourcePackage: String,
        val source: String,
        val squaresRead: Int,
        val castling: String = "-",
        val enPassant: String = "-",
        val halfmove: Int = 0,
        val fullmove: Int = 1,
        val flipped: Boolean? = null,
        val gameModeHint: String? = null,
        val variantHint: String? = null
    )

    /** Pure input record kept separate from Android nodes so parsing can be unit-tested. */
    internal data class NodeData(
        val label: String,
        val viewId: String,
        val square: String?,
        val squareBounds: Bounds?,
        val nodeBounds: Bounds?
    )

    private data class SquareObservation(
        var piece: Char? = null,
        var empty: Boolean = false,
        var bounds: Bounds? = null,
        var conflict: Boolean = false
    )

    private data class ParsedFen(
        val board: Array<CharArray>,
        val whiteToMove: Boolean,
        val castling: String,
        val enPassant: String,
        val halfmove: Int,
        val fullmove: Int
    )

    private val squarePattern = Regex(
        "(?i)(?:^|[^a-z0-9])([a-j])(10|[1-9])(?:$|[^a-z0-9])"
    )
    private val fenPattern = Regex(
        "(?<![A-Za-z0-9/])([1-8pnbrqkPNBRQK]+(?:/[1-8pnbrqkPNBRQK]+){7})\\s+([wb])(?:\\s+([-KQkqABCDEFGHabcdefgh]+|-)\\s+(-|[a-h][36])\\s+(\\d+)\\s+(\\d+))?",
        RegexOption.IGNORE_CASE
    )

    /**
     * Traverse a bounded portion of the active window. No screenshot or gesture APIs
     * are used here; this class only reads information the game exposes to accessibility.
     */
    fun read(root: AccessibilityNodeInfo?, packageName: String, gameMode: String? = null): Reading? {
        if (root == null || packageName.isBlank()) return null
        val nodes = ArrayList<NodeData>(256)
        collect(root, null, null, 0, nodes)
        return parseNodes(packageName, nodes, gameMode)
    }

    private fun collect(
        node: AccessibilityNodeInfo?,
        inheritedSquare: String?,
        inheritedSquareBounds: Bounds?,
        depth: Int,
        output: MutableList<NodeData>
    ) {
        if (node == null || depth > 24 || output.size >= 1800) return

        val text = node.text?.toString()?.trim().orEmpty()
        val description = node.contentDescription?.toString()?.trim().orEmpty()
        val viewId = runCatching { node.viewIdResourceName.orEmpty() }.getOrDefault("")
        val label = listOf(text, description).filter { it.isNotBlank() }.joinToString(" ")
        val explicitSquare = extractSquare(label + " " + viewId)
        val square = explicitSquare ?: inheritedSquare
        val bounds = Rect().also { node.getBoundsInScreen(it) }
            .takeIf { !it.isEmpty }
            ?.let { Bounds(it.left, it.top, it.right, it.bottom) }
        val squareBounds = when {
            explicitSquare != null -> bounds
            else -> inheritedSquareBounds
        }

        output += NodeData(
            label = label,
            viewId = viewId,
            square = square,
            squareBounds = squareBounds,
            nodeBounds = bounds
        )

        for (index in 0 until node.childCount) {
            val child = runCatching { node.getChild(index) }.getOrNull() ?: continue
            try {
                collect(child, square, squareBounds, depth + 1, output)
            } finally {
                @Suppress("DEPRECATION")
                child.recycle()
            }
            if (output.size >= 1800) break
        }
    }

    internal fun parseNodes(packageName: String, nodes: List<NodeData>, gameMode: String? = null): Reading? {
        if (nodes.isEmpty()) return null
        val allText = nodes.joinToString(" ") { it.label + " " + it.viewId }
        val lowerPackage = packageName.lowercase(Locale.ROOT)
        val lowerAllText = allText.lowercase(Locale.ROOT)
        val preferDraughts = gameMode.equals("checkers", ignoreCase = true) ||
            Regex("(checkers|draughts|makhos|dama)").containsMatchIn(lowerPackage) ||
            Regex("\\b(checker|draughts|crowned|man|dam)\\b").containsMatchIn(lowerAllText) ||
            Regex("\\bred\\s+(?:man|king|checker)\\b").containsMatchIn(lowerAllText)

        val fenMatch = if (gameMode.equals("checkers", ignoreCase = true)) null else fenPattern.find(allText)
        val parsedFen = fenMatch?.let { parseFen(it.groupValues) }
        if (parsedFen != null) {
            val cellBounds = collectSquareBounds(nodes)
            val boardBounds = cellBounds.first ?: findBoardContainer(nodes)
            return Reading(
                board = parsedFen.board,
                gridSize = 8,
                whiteToMove = parsedFen.whiteToMove,
                boardBounds = boardBounds,
                confidence = 0.99f,
                complete = true,
                sourcePackage = packageName,
                source = "accessibility-fen",
                squaresRead = 64,
                castling = parsedFen.castling,
                enPassant = parsedFen.enPassant,
                halfmove = parsedFen.halfmove,
                fullmove = parsedFen.fullmove,
                flipped = cellBounds.second,
                gameModeHint = "chess",
                variantHint = detectVariantHint("$lowerAllText $lowerPackage", false, 8, parsedFen.castling)
            )
        }

        val observations = LinkedHashMap<String, SquareObservation>()
        for (node in nodes) {
            val square = node.square ?: extractSquare(node.label + " " + node.viewId) ?: continue
            val lower = (node.label + " " + node.viewId).lowercase(Locale.ROOT)
            val piece = if (preferDraughts) parseDraughtsPiece(lower)
                else parseChessPiece(lower) ?: parseDraughtsPiece(lower)
            val isEmpty = isEmptySquare(lower)
            if (piece == null && !isEmpty) continue

            val observation = observations.getOrPut(square) { SquareObservation() }
            if (piece != null) {
                if (observation.empty || (observation.piece != null && observation.piece != piece)) {
                    observation.conflict = true
                } else {
                    observation.piece = piece
                }
            }
            if (isEmpty) {
                if (observation.piece != null) observation.conflict = true
                observation.empty = true
            }
            val candidateBounds = node.squareBounds ?: node.nodeBounds
            if (candidateBounds?.isUsable == true) {
                val current = observation.bounds
                if (current == null || candidateBounds.width * candidateBounds.height > current.width * current.height) {
                    observation.bounds = candidateBounds
                }
            }
        }

        if (observations.values.any { it.conflict }) return null
        val coordinates = observations.keys.mapNotNull(::parseCoordinate)
        if (coordinates.isEmpty()) return null
        val gridSize = if (
            coordinates.any { it.first >= 8 || it.second >= 8 } || observations.size >= 85
        ) 10 else 8
        val required = gridSize * gridSize
        val observedParity = coordinates.firstOrNull()?.let { (col, rankIndex) ->
            ((gridSize - 1 - rankIndex) + col) and 1
        }
        // Some draughts apps expose only the playable dark squares. Accept that
        // compact representation only when all 32/50 playable coordinates are
        // present and share one checkerboard parity; missing playable squares are
        // never assumed empty.
        val playableSquaresOnly = preferDraughts &&
            observations.size == required / 2 &&
            observedParity != null &&
            coordinates.all { (col, rankIndex) ->
                (((gridSize - 1 - rankIndex) + col) and 1) == observedParity
            }
        if (observations.size != required && !playableSquaresOnly) return null

        for (row in 0 until gridSize) for (col in 0 until gridSize) {
            val square = ('a'.code + col).toChar().toString() + (gridSize - row).toString()
            val observation = observations[square]
            if (observation == null) {
                // Only non-playable squares may be inferred empty in a sparse
                // draughts board. A missing playable square invalidates the read.
                if (!playableSquaresOnly || ((row + col) and 1) == observedParity) return null
            } else if (!observation.empty && observation.piece == null) {
                return null
            }
        }

        val board = Array(gridSize) { row ->
            CharArray(gridSize) { col ->
                val square = ('a'.code + col).toChar().toString() + (gridSize - row).toString()
                observations[square]?.piece ?: '.'
            }
        }
        val boundsAndFlip = collectSquareBounds(nodes, observations)
        val textForTurn = nodes.joinToString(" ") { it.label }.lowercase(Locale.ROOT)
        val draughtsPieces = board.any { row -> row.any { it == 'w' || it == 'W' } }
        val isDraughts = preferDraughts || draughtsPieces
        val turn = when {
            Regex("\\b(red|white|light)(?:'s)?\\s+(?:turn|move|to move|to play)\\b").containsMatchIn(textForTurn) -> true
            Regex("\\bblack(?:'s)?\\s+(?:turn|move|to move|to play)\\b").containsMatchIn(textForTurn) -> false
            else -> null
        }

        return Reading(
            board = board,
            gridSize = gridSize,
            whiteToMove = turn,
            boardBounds = boundsAndFlip.first,
            confidence = 0.96f,
            complete = true,
            sourcePackage = packageName,
            source = "accessibility-squares",
            squaresRead = required,
            flipped = boundsAndFlip.second,
            gameModeHint = if (isDraughts) "checkers" else "chess",
            variantHint = detectVariantHint("$lowerAllText $lowerPackage", isDraughts, gridSize)
                ?: if (isDraughts && gridSize == 8) "thai" else null
        )
    }

    private fun detectVariantHint(
        text: String,
        draughts: Boolean,
        gridSize: Int,
        castling: String? = null
    ): String? {
        val lower = text.lowercase(Locale.ROOT)
        return if (draughts) {
            when {
                gridSize == 10 -> "international"
                Regex("\\b(english|american)\\b").containsMatchIn(lower) -> "english"
                Regex("\\b(thai|makhos)\\b").containsMatchIn(lower) -> "thai"
                else -> null
            }
        } else {
            when {
                Regex("\\b(chess960|fischer\\s*random)\\b").containsMatchIn(lower) -> "chess960"
                Regex("\\b(makruk|thai chess)\\b").containsMatchIn(lower) -> "thai"
                castling?.any { it !in "KQkq-" } == true -> "chess960"
                else -> "international"
            }
        }
    }

    private fun parseFen(groups: List<String>): ParsedFen? {
        if (groups.size < 3) return null
        val ranks = groups[1].split('/')
        if (ranks.size != 8) return null
        val board = Array(8) { CharArray(8) { '.' } }
        for (row in 0 until 8) {
            var col = 0
            for (token in ranks[row]) {
                if (token in '1'..'8') {
                    col += token.digitToInt()
                } else if (token in "PNBRQKpnbrqk") {
                    if (col !in 0..7) return null
                    board[row][col++] = token
                } else {
                    return null
                }
                if (col > 8) return null
            }
            if (col != 8) return null
        }
        val whiteToMove = groups[2].equals("w", ignoreCase = true)
        val castling = groups.getOrNull(3)?.takeIf { it.isNotBlank() } ?: "-"
        val enPassant = groups.getOrNull(4)?.takeIf { it.isNotBlank() } ?: "-"
        val halfmove = groups.getOrNull(5)?.toIntOrNull() ?: 0
        val fullmove = groups.getOrNull(6)?.toIntOrNull() ?: 1
        if (halfmove < 0 || fullmove < 1) return null
        return ParsedFen(board, whiteToMove, castling, enPassant, halfmove, fullmove)
    }

    private fun extractSquare(value: String): String? {
        val matches = squarePattern.findAll(value).toList()
        if (matches.size != 1) return null
        val file = matches[0].groupValues[1].lowercase(Locale.ROOT)
        val rank = matches[0].groupValues[2]
        return file + rank
    }

    private fun parseCoordinate(square: String): Pair<Int, Int>? {
        val match = Regex("^([a-j])(10|[1-9])$", RegexOption.IGNORE_CASE).matchEntire(square) ?: return null
        val col = match.groupValues[1][0].lowercaseChar() - 'a'
        val rank = match.groupValues[2].toIntOrNull() ?: return null
        if (col !in 0..9 || rank !in 1..10) return null
        return col to rank - 1
    }

    private fun parseChessPiece(label: String): Char? {
        val symbolMap = mapOf(
            "♔" to 'K', "♕" to 'Q', "♖" to 'R', "♗" to 'B', "♘" to 'N', "♙" to 'P',
            "♚" to 'k', "♛" to 'q', "♜" to 'r', "♝" to 'b', "♞" to 'n', "♟" to 'p'
        )
        symbolMap.entries.firstOrNull { label.contains(it.key) }?.let { return it.value }

        val color = when {
            Regex("\\b(white|light)\\b").containsMatchIn(label) -> true
            Regex("\\b(black|dark)\\b").containsMatchIn(label) -> false
            else -> null
        } ?: return null
        val type = when {
            Regex("\\bking\\b").containsMatchIn(label) -> 'k'
            Regex("\\bqueen\\b").containsMatchIn(label) -> 'q'
            Regex("\\brook\\b").containsMatchIn(label) -> 'r'
            Regex("\\bbishop\\b").containsMatchIn(label) -> 'b'
            Regex("\\bknight\\b").containsMatchIn(label) -> 'n'
            Regex("\\bpawn\\b").containsMatchIn(label) -> 'p'
            else -> return null
        }
        return if (color) type.uppercaseChar() else type
    }

    private fun parseDraughtsPiece(label: String): Char? {
        val red = Regex("\\b(red|white|light)\\b").containsMatchIn(label)
        val black = Regex("\\b(black|dark)\\b").containsMatchIn(label)
        if (!red && !black) return null
        val king = Regex("\\b(king|crowned|dam)\\b").containsMatchIn(label)
        val man = Regex("\\b(man|piece|checker)\\b").containsMatchIn(label)
        if (!king && !man) return null
        return when {
            red && king -> 'W'
            red -> 'w'
            else -> if (king) 'B' else 'b'
        }
    }

    private fun isEmptySquare(label: String): Boolean =
        Regex("\\b(empty|vacant|blank|unoccupied|none|no piece)\\b").containsMatchIn(label) ||
            label.contains("ช่องว่าง") || label.contains("ไม่มีตัวหมาก")

    private fun collectSquareBounds(
        nodes: List<NodeData>,
        observations: Map<String, SquareObservation>? = null
    ): Pair<Bounds?, Boolean?> {
        val bounds = observations?.values?.mapNotNull { it.bounds }
            ?: nodes.mapNotNull { node ->
                if (node.square != null && (parseChessPiece(node.label.lowercase(Locale.ROOT)) != null ||
                        parseDraughtsPiece(node.label.lowercase(Locale.ROOT)) != null ||
                        isEmptySquare(node.label.lowercase(Locale.ROOT))
                    )) node.squareBounds ?: node.nodeBounds else null
            }
        if (bounds.size < 24) return findBoardContainer(nodes) to null
        val board = bounds.reduce(Bounds::union)
        val ratio = board.width.toFloat() / board.height.coerceAtLeast(1)
        if (board.width < 120 || board.height < 120 || ratio !in 0.72f..1.38f) {
            return findBoardContainer(nodes) to null
        }
        val observedSquares = observations?.keys ?: nodes.mapNotNull { it.square }.toSet()
        val coordinates = observedSquares.mapNotNull(::parseCoordinate)
        val gridSize = if (coordinates.any { it.first >= 8 || it.second >= 8 }) 10 else 8
        val lastFile = ('a'.code + gridSize - 1).toChar()
        val cornerSpecs = listOf(
            Triple("a1", 0, 1),
            Triple("${lastFile}1", gridSize - 1, 1),
            Triple("a${gridSize}", 0, gridSize),
            Triple("${lastFile}${gridSize}", gridSize - 1, gridSize)
        )
        val centerX = (board.left + board.right) / 2f
        val centerY = (board.top + board.bottom) / 2f
        val orientationVotes = cornerSpecs.mapNotNull { (square, file, rank) ->
            val corner = observations?.get(square)?.bounds
                ?: nodes.firstOrNull { it.square == square }?.squareBounds
            corner?.let {
                val actualRight = (it.left + it.right) / 2f > centerX
                val actualBottom = (it.top + it.bottom) / 2f > centerY
                val normalRight = file == gridSize - 1
                val normalBottom = rank == 1
                when {
                    actualRight == !normalRight && actualBottom == !normalBottom -> true
                    actualRight == normalRight && actualBottom == normalBottom -> false
                    else -> null
                }
            }
        }
        val flippedCount = orientationVotes.count { it }
        val normalCount = orientationVotes.count { !it }
        val flipped = when {
            flippedCount > normalCount -> true
            normalCount > flippedCount -> false
            else -> null
        }
        return board to flipped
    }

    private fun findBoardContainer(nodes: List<NodeData>): Bounds? {
        return nodes.asSequence()
            .filter { it.label.contains("board", true) || it.viewId.contains("board", true) }
            .mapNotNull { it.nodeBounds }
            .filter {
                val ratio = it.width.toFloat() / it.height.coerceAtLeast(1)
                it.width >= 160 && it.height >= 160 && ratio in 0.72f..1.38f
            }
            .maxByOrNull { it.width.toLong() * it.height.toLong() }
    }
}
