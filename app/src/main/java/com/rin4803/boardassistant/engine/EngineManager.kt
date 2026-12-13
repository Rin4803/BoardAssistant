package com.rin4803.boardassistant.engine

import android.content.Context

class EngineManager(private val context: Context) {
    private var engine: UciEngine? = null

    @Synchronized fun analyse(position: ChessPosition): List<EngineLine> {
        val prefs = context.getSharedPreferences("analysis_settings", Context.MODE_PRIVATE)
        val mode = AnalysisMode.forId(prefs.getString(AnalysisMode.KEY, AnalysisMode.DEFAULT_ID))

        // Presets own their depth and line count. The legacy depth and top-three
        // controls remain available in Custom mode without weakening the presets.
        val depth = if (mode.id == AnalysisMode.CUSTOM_ID) {
            prefs.getInt("depth", 14).coerceIn(1, 18)
        } else {
            mode.depth
        }
        val multiPv = if (mode.id == AnalysisMode.CUSTOM_ID) {
            if (prefs.getBoolean("top3", false)) 3 else 1
        } else {
            mode.multiPv
        }
        val moveTimeMs = mode.moveTimeMs

        val executable = EnginePack.installStockfish(context) ?: return emptyList()
        val active = engine ?: UciEngine(executable.absolutePath).also { engine = it }
        return active.analyse(position.fen(), depth, multiPv, moveTimeMs)
    }

    @Synchronized fun close() { engine?.stop(); engine = null }
}
