package com.rin4803.boardassistant.engine

import android.content.Context

class EngineManager(private val context: Context) {
    fun analyse(position: ChessPosition): List<EngineLine> {
        val prefs = context.getSharedPreferences("analysis_settings", Context.MODE_PRIVATE)
        val depth = prefs.getInt("depth", 6)
        val multiPv = if (prefs.getBoolean("top3", false)) 3 else 1
        val executable = EnginePack.installStockfish(context) ?: return emptyList()
        val engine = UciEngine(executable.absolutePath)
        return try { engine.analyse(position.fen(), depth, multiPv) } finally { engine.stop() }
    }
}
