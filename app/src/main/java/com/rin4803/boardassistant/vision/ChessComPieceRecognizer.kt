package com.rin4803.boardassistant.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlin.math.abs

/**
 * Offline Chess.com piece-template recognizer.
 *
 * Theme-specific light/dark templates are preferred. Unsuffixed piece images are also
 * used as a fallback for a square colour when the asset pack has no explicit variant.
 */
class ChessComPieceRecognizer(private val context: Context) {
    data class SquareResult(val piece: Char?, val confidence: Float)

    data class Result(
        val board: Array<CharArray>,
        val confidence: Float,
        val unknownSquares: Int,
        val complete: Boolean
    )

    private data class Template(
        val piece: Char,
        val parity: Int,
        val image: Bitmap,
        val foreground: BooleanArray
    )

    private val templates = mutableListOf<Template>()
    private val unsuffixedTemplates = mutableListOf<Pair<Char, Bitmap>>()
    private val empty = arrayOfNulls<Bitmap>(2)

    init {
        val names = context.assets.list("chesscom_default") ?: emptyArray()
        for (name in names.filter { it.endsWith(".png") }.sorted()) {
            val decoded = context.assets.open("chesscom_default/$name")
                .use { BitmapFactory.decodeStream(it) }
                ?: continue
            val bitmap = if (decoded.width == 96 && decoded.height == 96) {
                decoded
            } else {
                Bitmap.createScaledBitmap(decoded, 96, 96, true).also {
                    if (it !== decoded) decoded.recycle()
                }
            }

            val base = name.removeSuffix(".png")
            when (base) {
                "empty_light" -> {
                    empty[0] = bitmap
                    continue
                }
                "empty_dark" -> {
                    empty[1] = bitmap
                    continue
                }
            }

            val parts = base.split('_')
            if (parts.size < 2) {
                bitmap.recycle()
                continue
            }

            val piece = pieceCode(parts[0], parts[1])
            if (piece == null) {
                bitmap.recycle()
                continue
            }

            if (parts.size == 2) {
                // Legacy/default artwork without an explicit light/dark square suffix.
                unsuffixedTemplates += piece to bitmap
                continue
            }

            val parity = when (parts[2]) {
                "light" -> 0
                "dark" -> 1
                else -> {
                    bitmap.recycle()
                    continue
                }
            }
            templates += Template(piece, parity, bitmap, BooleanArray(96 * 96))
        }

        // Build foreground masks for explicit light/dark assets.
        for (template in templates) {
            val background = empty[template.parity] ?: continue
            buildForegroundMask(template.image, background, template.foreground)
        }

        // Fill missing piece/square-colour combinations from the unsuffixed artwork.
        // This covers assets such as black_king.png and white_queen.png that otherwise
        // disappear from the classifier because they do not have a light/dark suffix.
        for ((piece, image) in unsuffixedTemplates) {
            for (parity in 0..1) {
                val exists = templates.any { it.piece == piece && it.parity == parity }
                if (exists) continue
                val background = empty[parity] ?: continue
                val mask = BooleanArray(96 * 96)
                buildForegroundMask(image, background, mask)
                templates += Template(piece, parity, image, mask)
            }
        }
    }

    fun recognize(
        boardBitmap: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ): Result {
        val board = Array(8) { CharArray(8) { '.' } }
        var confidenceSum = 0f
        var unknown = 0

        for (row in 0 until 8) for (col in 0 until 8) {
            val square = cropSquare(boardBitmap, left, top, right, bottom, row, col)
            val result = try {
                classify(square, (row + col) and 1)
            } finally {
                square.recycle()
            }
            if (result.piece == null) {
                unknown++
            } else {
                board[row][col] = result.piece
            }
            confidenceSum += result.confidence
        }

        val confidence = confidenceSum / 64f
        return Result(
            board,
            confidence,
            unknown,
            unknown == 0 && confidence >= 0.70f && validKings(board)
        )
    }

    private fun pieceCode(color: String, type: String): Char? {
        val white = color == "white"
        val black = color == "black"
        if (!white && !black) return null
        return when (type) {
            "king" -> if (white) 'K' else 'k'
            "queen" -> if (white) 'Q' else 'q'
            "rook" -> if (white) 'R' else 'r'
            "bishop" -> if (white) 'B' else 'b'
            "knight" -> if (white) 'N' else 'n'
            "pawn" -> if (white) 'P' else 'p'
            else -> null
        }
    }

    private fun buildForegroundMask(image: Bitmap, background: Bitmap, output: BooleanArray) {
        for (y in 0 until 96) for (x in 0 until 96) {
            val source = image.getPixel(x, y)
            val emptyPixel = background.getPixel(x, y)
            val delta =
                abs((source shr 16 and 255) - (emptyPixel shr 16 and 255)) +
                abs((source shr 8 and 255) - (emptyPixel shr 8 and 255)) +
                abs((source and 255) - (emptyPixel and 255))
            output[y * 96 + x] = delta > 42
        }
    }

    private fun cropSquare(
        bitmap: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        row: Int,
        col: Int
    ): Bitmap {
        val width = right - left
        val height = bottom - top
        val x = left + col * width / 8
        val y = top + row * height / 8
        val x2 = left + (col + 1) * width / 8
        val y2 = top + (row + 1) * height / 8
        val insetX = ((x2 - x) * 0.08f).toInt().coerceAtLeast(1)
        val insetY = ((y2 - y) * 0.08f).toInt().coerceAtLeast(1)
        val crop = Bitmap.createBitmap(
            bitmap,
            x + insetX,
            y + insetY,
            (x2 - x - insetX * 2).coerceAtLeast(2),
            (y2 - y - insetY * 2).coerceAtLeast(2)
        )
        return Bitmap.createScaledBitmap(crop, 96, 96, true).also {
            if (it !== crop) crop.recycle()
        }
    }

    private fun classify(square: Bitmap, parity: Int): SquareResult {
        val background = empty[parity] ?: return SquareResult(null, 0f)
        val emptyScore = pixelDistance(square, background, null)
        var best: Template? = null
        var bestScore = Float.MAX_VALUE
        var secondScore = Float.MAX_VALUE

        for (template in templates) {
            if (template.parity != parity) continue
            val score = pixelDistance(square, template.image, template.foreground)
            if (score < bestScore) {
                secondScore = bestScore
                bestScore = score
                best = template
            } else if (score < secondScore) {
                secondScore = score
            }
        }

        if (best == null) return SquareResult(null, 0f)
        if (emptyScore < 20f && emptyScore < bestScore * 0.85f) {
            return SquareResult('.', (1f - emptyScore / 255f).coerceIn(0f, 1f))
        }

        val margin = if (secondScore.isFinite()) {
            (secondScore - bestScore) / secondScore.coerceAtLeast(1f)
        } else {
            0f
        }
        val confidence = (1f - bestScore / 255f) * 0.65f +
            margin.coerceIn(0f, 1f) * 0.35f
        return if (confidence >= 0.58f) {
            SquareResult(best.piece, confidence.coerceIn(0f, 1f))
        } else {
            SquareResult(null, confidence.coerceIn(0f, 1f))
        }
    }

    private fun pixelDistance(a: Bitmap, b: Bitmap, mask: BooleanArray?): Float {
        var sum = 0f
        var count = 0
        for (y in 4 until 92 step 4) for (x in 4 until 92 step 4) {
            val index = y * 96 + x
            if (mask != null && !mask[index]) continue
            val first = a.getPixel(x, y)
            val second = b.getPixel(x, y)
            sum += (
                abs((first shr 16 and 255) - (second shr 16 and 255)) +
                abs((first shr 8 and 255) - (second shr 8 and 255)) +
                abs((first and 255) - (second and 255))
            ) / 3f
            count++
        }
        return if (count == 0) 255f else sum / count
    }

    private fun validKings(board: Array<CharArray>): Boolean {
        var white = 0
        var black = 0
        for (row in board) for (piece in row) {
            if (piece == 'K') white++
            if (piece == 'k') black++
        }
        return white == 1 && black == 1
    }
}
