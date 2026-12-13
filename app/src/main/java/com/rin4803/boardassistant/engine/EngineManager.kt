package com.rin4803.boardassistant.engine

import android.content.Context

class EngineManager(private val context: Context) {
    private var engine: UciEngine? = null

    @Synchronized fun analyse(position: ChessPosition): List<EngineLine> {
        val prefs = context.getSharedPreferences("analysis_settings", Context.MODE_PRIVATE)
        val mode = AnalysisMode.forId(prefs.getString(AnalysisMode.KEY, AnalysisMode.DEFAULT_ID))

        // Keep the existing depth control as an optional ceiling for people upgrading
        // from older builds. New installs use the selected preset's own depth.
        val depthCeiling = if (prefs.contains("depth")) {
            prefs.getInt("depth", mode.depth).coerceIn(1, 18)
        } else {
            mode.depth
        }
        val depth = minOf(mode.depth, depthCeiling)
        val showTopThree = prefs.getBoolean("top3", false)
        val multiPv = if (mode.id == AnalysisMode.CUSTOM_ID) {
            if (showTopThree) 3 else 1
        } else {
            maxOf(mode.multiPv, if (showTopThree) 3 else 1)
        }
        val moveTimeMs = mode.moveTimeMs

        val executable = EnginePack.installStockfish(context) ?: return emptyList()
        val active = engine ?: UciEngine(executable.absolutePath).also { engine = it }
        return active.analyse(position.fen(), depth, multiPv, moveTimeMs)
    }

    @Synchronized fun close() { engine?.stop(); engine = null }
}
