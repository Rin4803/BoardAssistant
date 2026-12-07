package com.rin4803.boardassistant.vision

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.GZIPInputStream

/**
 * Thai-draughts square classifier. Input is 32x32 RGB normalized to [0,1],
 * matching boardmodel/draughts/contract.json. Output order is .MKmk.
 */
class ThaiCheckersPieceRecognizer(context: Context) : AutoCloseable {
    data class Result(
        val board: Array<CharArray>,
        val confidence: Float,
        val unknownSquares: Int,
        val complete: Boolean
    )

    private val interpreter: Interpreter
    private val input = ByteBuffer.allocateDirect(32 * 32 * 3 * 4).order(ByteOrder.nativeOrder())
    private val output = Array(1) { FloatArray(5) }

    init {
        interpreter = Interpreter(loadModel(context), Interpreter.Options().setNumThreads(2))
        val inputTensor = interpreter.getInputTensor(0)
        val outputTensor = interpreter.getOutputTensor(0)
        require(inputTensor.dataType() == org.tensorflow.lite.DataType.FLOAT32) {
            "Thai checkers model input must be FLOAT32"
        }
        require(inputTensor.shape().takeLast(3) == listOf(32, 32, 3)) {
            "Thai checkers model input must end in [32, 32, 3]"
        }
        require(outputTensor.shape().last() == 5) {
            "Thai checkers model must return five classes"
        }
    }

    fun recognize(bitmap: Bitmap, left: Int, top: Int, right: Int, bottom: Int): Result {
        val board = Array(8) { CharArray(8) { '.' } }
        val x0 = left.coerceIn(0, bitmap.width - 1)
        val y0 = top.coerceIn(0, bitmap.height - 1)
        val x1 = right.coerceIn(x0 + 1, bitmap.width)
        val y1 = bottom.coerceIn(y0 + 1, bitmap.height)
        val boardWidth = x1 - x0
        val boardHeight = y1 - y0
        var confidenceSum = 0f
        var unknown = 0

        for (row in 0 until 8) for (col in 0 until 8) {
            val cellLeft = x0 + col * boardWidth / 8
            val cellTop = y0 + row * boardHeight / 8
            val cellRight = x0 + (col + 1) * boardWidth / 8
            val cellBottom = y0 + (row + 1) * boardHeight / 8
            val crop = Bitmap.createBitmap(
                bitmap, cellLeft, cellTop,
                (cellRight - cellLeft).coerceAtLeast(2),
                (cellBottom - cellTop).coerceAtLeast(2)
            )
            val tile = Bitmap.createScaledBitmap(crop, 32, 32, true)
            if (tile !== crop) crop.recycle()
            try {
                fillInput(tile)
                interpreter.run(input, output)
                var bestIndex = 0
                var bestProbability = Float.NEGATIVE_INFINITY
                for (index in output[0].indices) {
                    if (output[0][index] > bestProbability) {
                        bestProbability = output[0][index]
                        bestIndex = index
                    }
                }
                confidenceSum += bestProbability.coerceIn(0f, 1f)
                if (bestProbability >= MIN_SQUARE_CONFIDENCE) {
                    board[row][col] = CLASS_PIECES[bestIndex]
                } else {
                    unknown++
                }
            } finally {
                tile.recycle()
            }
        }
        val confidence = confidenceSum / 64f
        return Result(board, confidence, unknown, unknown == 0 && confidence >= MIN_BOARD_CONFIDENCE)
    }

    private fun fillInput(tile: Bitmap) {
        input.clear()
        val pixels = IntArray(32 * 32)
        tile.getPixels(pixels, 0, 32, 0, 0, 32, 32)
        for (pixel in pixels) {
            input.putFloat(((pixel shr 16) and 0xFF) / 255f)
            input.putFloat(((pixel shr 8) and 0xFF) / 255f)
            input.putFloat((pixel and 0xFF) / 255f)
        }
        input.rewind()
    }

    private fun loadModel(context: Context): ByteBuffer {
        val compressed = File(context.codeCacheDir, COMPRESSED_FILE_NAME)
        if (!compressed.exists() || compressed.length() != EXPECTED_COMPRESSED_BYTES) {
            compressed.outputStream().use { target ->
                for (part in 0 until MODEL_PART_COUNT) {
                    val name = MODEL_PART_PREFIX + part.toString().padStart(2, '0')
                    context.assets.open(name).use { source -> source.copyTo(target) }
                }
            }
        }
        require(compressed.length() == EXPECTED_COMPRESSED_BYTES) {
            "Thai checkers model archive is incomplete"
        }

        val model = File(context.codeCacheDir, MODEL_FILE_NAME)
        if (!model.exists() || model.length() != EXPECTED_MODEL_BYTES) {
            GZIPInputStream(compressed.inputStream()).use { source ->
                model.outputStream().use { target -> source.copyTo(target) }
            }
        }
        require(model.length() == EXPECTED_MODEL_BYTES) {
            "Thai checkers model has an unexpected size"
        }
        return FileInputStream(model).use { stream ->
            stream.channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0L, model.length())
                .order(ByteOrder.nativeOrder())
        }
    }

    override fun close() = interpreter.close()

    companion object {
        private const val MODEL_PART_PREFIX = "boardmodel/draughts/square.tflite.gz.part"
        private const val MODEL_PART_COUNT = 14
        private const val EXPECTED_COMPRESSED_BYTES = 164190L
        private const val COMPRESSED_FILE_NAME = "thai-checkers-square.tflite.gz"
        private const val MODEL_FILE_NAME = "thai-checkers-square.tflite"
        private const val EXPECTED_MODEL_BYTES = 181108L
        private const val MIN_SQUARE_CONFIDENCE = 0.58f
        private const val MIN_BOARD_CONFIDENCE = 0.72f
        private val CLASS_PIECES = charArrayOf('.', 'r', 'R', 'b', 'B')
    }
}
