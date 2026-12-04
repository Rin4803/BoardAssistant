package com.rin4803.boardassistant.vision

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlin.math.abs

/**
 * Offline recognizer for the Chess.com board theme captured from the supplied reference.
 * It is deliberately conservative: unknown/low-confidence squares are returned as unknown
 * and must not be sent to the engine.
 */
class ChessComPieceRecognizer(private val context: Context) {
    data class SquareResult(val piece: Char?, val confidence: Float)
    data class Result(
        val board: Array<CharArray>,
        val confidence: Float,
        val unknownSquares: Int,
        val complete: Boolean
    )

    private data class Template(val piece: Char, val parity: Int, val image: Bitmap, val foreground: BooleanArray)

    private val templates = mutableListOf<Template>()
    private val empty = arrayOfNulls<Bitmap>(2)

    init {
        val names = context.assets.list("chesscom_default") ?: emptyArray()
        for (name in names.filter { it.endsWith(".png") }) {
            val bitmap = context.assets.open("chesscom_default/$name").use(BitmapFactory::decodeStream)
                ?: continue
            val base = name.removeSuffix(".png")
            if (base == "empty_light") empty[0] = bitmap
            else if (base == "empty_dark") empty[1] = bitmap
            else {
                val parts = base.split('_')
                if (parts.size < 3) continue
                val color = parts[0]
                val type = parts[1]
                val parity = if (parts[2] == "light") 0 else 1
                val piece = when (type) {
                    "king" -> if (color == "white") 'K' else 'k'
                    "queen" -> if (color == "white") 'Q' else 'q'
                    "rook" -> if (color == "white") 'R' else 'r'
                    "bishop" -> if (color == "white") 'B' else 'b'
                    "knight" -> if (color == "white") 'N' else 'n'
                    "pawn" -> if (color == "white") 'P' else 'p'
                    else -> null
                } ?: continue
                templates += Template(piece, parity, bitmap, BooleanArray(96 * 96))
            }
        }
        val light = empty[0]
        val dark = empty[1]
        for (template in templates) {
            val background = if (template.parity == 0) light else dark
            if (background == null) continue
            for (y in 0 until 96) for (x in 0 until 96) {
                val a = template.image.getPixel(x, y)
                val b = background.getPixel(x, y)
                val delta = abs((a shr 16 and 255) - (b shr 16 and 255)) +
                    abs((a shr 8 and 255) - (b shr 8 and 255)) +
                    abs((a and 255) - (b and 255))
                template.foreground[y * 96 + x] = delta > 42
            }
        }
    }

    fun recognize(boardBitmap: Bitmap, left: Int, top: Int, right: Int, bottom: Int): Result {
        val board = Array(8) { CharArray(8) { '.' } }
        var confidenceSum = 0f
        var unknown = 0
        for (row in 0 until 8) for (col in 0 until 8) {
            val square = cropSquare(boardBitmap, left, top, right, bottom, row, col)
            val result = classify(square, (row + col) and 1)
            square.recycle()
            if (result.piece == null) unknown++ else board[row][col] = result.piece
            confidenceSum += result.confidence
        }
        val confidence = confidenceSum / 64f
        return Result(board, confidence, unknown, unknown == 0 && confidence >= 0.70f && validKings(board))
    }

    private fun cropSquare(bitmap: Bitmap, left: Int, top: Int, right: Int, bottom: Int, row: Int, col: Int): Bitmap {
        val width = right - left
        val height = bottom - top
        val x = left + col * width / 8
        val y = top + row * height / 8
        val x2 = left + (col + 1) * width / 8
        val y2 = top + (row + 1) * height / 8
        val insetX = ((x2 - x) * 0.08f).toInt().coerceAtLeast(1)
        val insetY = ((y2 - y) * 0.08f).toInt().coerceAtLeast(1)
        return Bitmap.createBitmap(bitmap, x + insetX, y + insetY, (x2 - x - insetX * 2).coerceAtLeast(2), (y2 - y - insetY * 2).coerceAtLeast(2))
            .let { Bitmap.createScaledBitmap(it, 96, 96, true).also { scaled -> if (scaled !== it) it.recycle() } }
    }

    private fun classify(square: Bitmap, parity: Int): SquareResult {
        val background = empty[parity] ?: return SquareResult(null, 0f)
        val emptyScore = pixelDistance(square, background, null)
        var best: Template? = null
        var bestScore = Float.MAX_VALUE
        var second = Float.MAX_VALUE
        for (template in templates) {
            if (template.parity != parity) continue
            val score = pixelDistance(square, template.image, template.foreground)
            if (score < bestScore) { second = bestScore; bestScore = score; best = template }
            else if (score < second) second = score
        }
        val pieceScore = if (best == null) Float.MAX_VALUE else bestScore
        if (emptyScore < 20f && emptyScore < pieceScore * 0.85f) return SquareResult('.', (1f - emptyScore / 255f).coerceIn(0f, 1f))
        val margin = (second - pieceScore) / second.coerceAtLeast(1f)
        val confidence = (1f - pieceScore / 255f) * 0.65f + margin.coerceIn(0f, 1f) * 0.35f
        return if (best != null && confidence >= 0.58f) SquareResult(best.piece, confidence) else SquareResult(null, confidence.coerceIn(0f, 1f))
    }

    private fun pixelDistance(a: Bitmap, b: Bitmap, mask: BooleanArray?): Float {
        var sum = 0f
        var count = 0
        for (y in 4 until 92 step 4) for (x in 4 until 92 step 4) {
            val i = y * 96 + x
            if (mask != null && !mask[i]) continue
            val p = a.getPixel(x, y); val q = b.getPixel(x, y)
            sum += (abs((p shr 16 and 255) - (q shr 16 and 255)) + abs((p shr 8 and 255) - (q shr 8 and 255)) + abs((p and 255) - (q and 255))) / 3f
            count++
        }
        return if (count == 0) 255f else sum / count
    }

    private fun validKings(board: Array<CharArray>): Boolean {
        var white = 0; var black = 0
        for (row in board) for (piece in row) { if (piece == 'K') white++; if (piece == 'k') black++ }
        return white == 1 && black == 1
    }
}
