package com.rin4803.boardassistant.vision

import android.graphics.Bitmap
import kotlin.math.abs

/** Lightweight offline board reader. It reports square luminance/color features without network calls. */
object BoardAnalyzer {
    data class Result(val size: Int, val cells: List<List<String>>, val confidence: Float)

    fun analyze(bitmap: Bitmap, left: Int = 0, top: Int = 0, right: Int = bitmap.width, bottom: Int = bitmap.height, size: Int = 8): Result {
        val w = (right - left).coerceAtLeast(size)
        val h = (bottom - top).coerceAtLeast(size)
        val cells = ArrayList<List<String>>(size)
        var contrast = 0f
        for (row in 0 until size) {
            val line = ArrayList<String>(size)
            for (col in 0 until size) {
                val x0 = left + col * w / size
                val y0 = top + row * h / size
                val x1 = left + (col + 1) * w / size
                val y1 = top + (row + 1) * h / size
                var sum = 0L; var count = 0
                for (y in y0 until y1 step maxOf(1, (y1-y0)/8)) for (x in x0 until x1 step maxOf(1, (x1-x0)/8)) {
                    val p = bitmap.getPixel(x.coerceIn(0, bitmap.width-1), y.coerceIn(0, bitmap.height-1))
                    sum += ((p shr 16 and 255) * 299 + (p shr 8 and 255) * 587 + (p and 255) * 114) / 1000
                    count++
                }
                val mean = if (count == 0) 0 else (sum / count).toInt()
                val even = (row + col) % 2 == 0
                val expected = if (even) 150 else 100
                contrast += abs(mean - expected) / 255f
                line += if (mean > 210) "bright" else if (mean < 45) "dark" else "unknown"
            }
            cells += line
        }
        return Result(size, cells, (1f - contrast / (size * size)).coerceIn(0f, 1f))
    }
}
