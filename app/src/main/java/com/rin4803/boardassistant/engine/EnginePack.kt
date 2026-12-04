package com.rin4803.boardassistant.engine

import android.content.Context
import java.io.File

object EnginePack {
    fun installStockfish(context: Context): File? = try {
        val out = File(context.filesDir, "stockfish-arm64")
        if (!out.exists() || out.length() < 1_000_000L) context.assets.open("stockfish-arm64").use { input -> out.outputStream().use { input.copyTo(it) } }
        out.setExecutable(true, false)
        out.takeIf { it.canExecute() && it.length() > 1_000_000L }
    } catch (_: Exception) { null }
}
