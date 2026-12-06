package com.rin4803.boardassistant.vision

import android.graphics.Rect
import android.graphics.RectF
import android.view.accessibility.AccessibilityNodeInfo
import java.util.Locale

/**
 * Reads a chess position only when the accessibility tree exposes all 64 named squares.
 * It rejects piece-only lists: missing squares must never be guessed as empty.
 */
object AccessibilityBoardReader {
    data class Result(
        val board: Array<CharArray>,
        val bounds: RectF,
        val whiteToMove: Boolean?,
        val flipped: Boolean,
        val confidence: Float
    )

    private val squarePattern = Regex("""(?i)(?:square[_\s:/-]*)?([a-h][1-8])(?:\b|$)""")
    private val pieceWords = mapOf(
        "king" to 'K', "queen" to 'Q', "rook" to 'R',
        "bishop" to 'B', "knight" to 'N', "pawn" to 'P'
    )

    fun read(root: AccessibilityNodeInfo?): Result? {
        if (root == null) return null
        val pieces = CharArray(64) { '?' }
        val seen = BooleanArray(64)
        val centers = arrayOfNulls<Pair<Float, Float>>(64)
        val boardBounds = Rect()
        var hasBounds = false
        var whiteToMove: Boolean? = null

        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 24) return
            val text = node.text?.toString().orEmpty()
            val description = node.contentDescription?.toString().orEmpty()
            val viewId = node.viewIdResourceName.orEmpty()
            val combined = listOf(text, description, viewId).joinToString(" ").lowercase(Locale.ROOT)

            if (whiteToMove == null) {
                whiteToMove = when {
                    Regex("""\b(white|light)\s+(to move|turn)\b""").containsMatchIn(combined) -> true
                    Regex("""\b(black|dark)\s+(to move|turn)\b""").containsMatchIn(combined) -> false
                    else -> null
                }
            }

            val squareMatch = squarePattern.find(combined)
            if (squareMatch != null) {
                val square = squareMatch.groupValues[1].lowercase(Locale.ROOT)
                val file = square[0] - 'a'
                val rank = square[1] - '1'
                val index = (7 - rank) * 8 + file
                val piece = parsePiece(combined)
                val explicitlySquare = viewId.contains("square", true) ||
                    node.className?.toString()?.contains("square", true) == true ||
                    combined.contains("empty") || combined.contains("vacant")
                if (piece != null || explicitlySquare) {
                    if (!seen[index] || piece != null) {
                        pieces[index] = piece ?: '.'
                        seen[index] = true
                    }
                    val rect = Rect()
                    node.getBoundsInScreen(rect)
                    if (!rect.isEmpty) {
                        centers[index] = rect.exactCenterX() to rect.exactCenterY()
                        if (!hasBounds) {
                            boardBounds.set(rect)
                            hasBounds = true
                        } else {
                            boardBounds.union(rect)
                        }
                    }
                }
            }

            for (i in 0 until node.childCount) {
                val child = try { node.getChild(i) } catch (_: Exception) { null }
                if (child != null) {
                    try { visit(child, depth + 1) } finally { child.recycle() }
                }
            }
        }

        visit(root, 0)
        if (seen.any { !it } || !hasBounds || boardBounds.width() <= 0 || boardBounds.height() <= 0) {
            return null
        }
        val aspect = boardBounds.width().toFloat() / boardBounds.height().toFloat()
        if (aspect !in 0.88f..1.12f) return null

        val board = Array(8) { row -> CharArray(8) { col -> pieces[row * 8 + col] } }
        val a1 = centers[56]
        val h1 = centers[63]
        val a8 = centers[0]
        val flipped = if (a1 != null && h1 != null && a8 != null) {
            a1.first > h1.first || a1.second < a8.second
        } else false

        return Result(
            board = board,
            bounds = RectF(boardBounds),
            whiteToMove = whiteToMove,
            flipped = flipped,
            confidence = seen.count { it } / 64f
        )
    }

    private fun parsePiece(value: String): Char? {
        val isWhite = Regex("""\b(white|light)\b""").containsMatchIn(value)
        val isBlack = Regex("""\b(black|dark)\b""").containsMatchIn(value)
        if (isWhite == isBlack) return null
        val type = pieceWords.entries.firstOrNull { (word, _) ->
            Regex("""\b$word\b""").containsMatchIn(value)
        }?.value ?: return null
        return if (isWhite) type else type.lowercaseChar()
    }
}