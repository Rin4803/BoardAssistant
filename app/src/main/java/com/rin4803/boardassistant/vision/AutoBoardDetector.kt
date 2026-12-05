package com.rin4803.boardassistant.vision

import android.graphics.Bitmap
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Finds the most board-like square in a captured frame without app-specific coordinates. */
object AutoBoardDetector {
    data class Detection(val rect: RectF, val gridSize: Int, val confidence: Float)

    fun detect(frame: Bitmap, preferredGridSize: Int? = null): Detection? {
        if (frame.width < 240 || frame.height < 240) return null
        val scale = min(1f, 720f / max(frame.width, frame.height))
        val small = if (scale < 1f) Bitmap.createScaledBitmap(frame, (frame.width * scale).toInt(), (frame.height * scale).toInt(), true) else frame
        try {
            var best: Detection? = null
            val minSide = (small.width * 0.28f).toInt().coerceAtLeast(120)
            // Chess.com commonly renders the board edge-to-edge. Allow a candidate
            // almost as wide as the display so a high-contrast sub-grid cannot win.
            val maxSide = (min(small.width, small.height) * 0.995f).toInt()
            val gridSizes = preferredGridSize
                ?.takeIf { it == 8 || it == 10 }
                ?.let { intArrayOf(it) }
                ?: intArrayOf(8, 10)
            var side = minSide
            while (side <= maxSide) {
                val step = max(12, side / 12)
                for (top in 0..(small.height - side) step step) for (left in 0..(small.width - side) step step) {
                    for (grid in gridSizes) {
                            val textureScore = scoreGrid(small, left, top, side, grid)
                            val widthRatio = side.toFloat() / min(small.width, small.height).toFloat()
                            val horizontalEdge = if (left <= step || left + side >= small.width - step) 1f else 0f
                            val boardPrior = widthRatio * 0.16f + horizontalEdge * 0.08f
                            val score = (textureScore + boardPrior).coerceIn(0f, 1f)
                        if (score > (best?.confidence ?: 0f)) best = Detection(
                            RectF(left / scale, top / scale, (left + side) / scale, (top + side) / scale), grid, score
                        )
                    }
                }
                side += max(16, minSide / 5)
            }
            return best?.takeIf { it.confidence >= 0.62f }
        } finally { if (small !== frame) small.recycle() }
    }

    private fun scoreGrid(b: Bitmap, left: Int, top: Int, side: Int, grid: Int): Float {
        val means = Array(grid) { FloatArray(grid) }
        var minV = 255f; var maxV = 0f
        for (r in 0 until grid) for (c in 0 until grid) {
            val x0 = left + c * side / grid; val y0 = top + r * side / grid
            val x1 = left + (c + 1) * side / grid; val y1 = top + (r + 1) * side / grid
            var sum = 0f; var n = 0
            // Sample an inset ring, reducing the influence of a piece in the centre.
            val insetX = max(2, (x1 - x0) / 5); val insetY = max(2, (y1 - y0) / 5)
            for (y in (y0 + insetY)..(y1 - insetY) step max(2, (y1-y0)/6)) for (x in (x0 + insetX)..(x1 - insetX) step max(2, (x1-x0)/6)) {
                val p = b.getPixel(x.coerceIn(0, b.width - 1), y.coerceIn(0, b.height - 1))
                sum += luminance(p); n++
            }
            val m = if (n == 0) 0f else sum / n
            means[r][c] = m; minV = min(minV, m); maxV = max(maxV, m)
        }
        val range = (maxV - minV) / 255f
        var alternation = 0f; var neighbours = 0f; var smooth = 0f
        for (r in 0 until grid) for (c in 0 until grid) {
            if (c + 1 < grid) { alternation += abs(means[r][c] - means[r][c+1]) / 255f; neighbours++ }
            if (r + 1 < grid) { alternation += abs(means[r][c] - means[r+1][c]) / 255f; neighbours++ }
            val expected = (means[r][c] + (if ((r+c)%2==0) range*64 else -range*64)).coerceIn(0f,255f)
            smooth += 1f - abs(means[r][c] - expected) / 255f
        }
        val alternationScore = (alternation / neighbours.coerceAtLeast(1f) * 3.2f).coerceIn(0f, 1f)
        val contrastScore = (range * 2.6f).coerceIn(0f, 1f)
        val smoothScore = (smooth / (grid * grid)).coerceIn(0f, 1f)
        val squareScore = if (side > 0) 1f else 0f
        return (alternationScore * .48f + contrastScore * .24f + smoothScore * .18f + squareScore * .10f).coerceIn(0f, 1f)
    }

    private fun luminance(pixel: Int): Float = ((pixel shr 16 and 255) * .299f + (pixel shr 8 and 255) * .587f + (pixel and 255) * .114f)
}
