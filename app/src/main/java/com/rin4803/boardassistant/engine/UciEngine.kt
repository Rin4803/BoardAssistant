package com.rin4803.boardassistant.engine

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.TimeUnit

/** UCI facade. The executable is supplied by the offline engine pack on the device. */
class UciEngine(private val executable: String) {
    private var process: Process? = null
    private var input: BufferedReader? = null
    private var output: OutputStreamWriter? = null
    private var configuredMultiPv = -1
    private var baseOptionsConfigured = false

    @Synchronized fun start(): Boolean = try {
        process = ProcessBuilder(executable).redirectErrorStream(true).start()
        input = BufferedReader(InputStreamReader(process!!.inputStream)); output = OutputStreamWriter(process!!.outputStream)
        send("uci"); waitFor("uciok", 3000); true
    } catch (_: Exception) { stop(); false }

    @Synchronized fun configure(depth: Int, multiPv: Int) {
        var changed = false
        if (!baseOptionsConfigured) { send("setoption name Threads value 1"); send("setoption name Hash value 32"); send("setoption name UCI_LimitStrength value false"); baseOptionsConfigured = true; changed = true }
        val requested = multiPv.coerceIn(1, 3)
        if (configuredMultiPv != requested) { send("setoption name MultiPV value $requested"); configuredMultiPv = requested; changed = true }
        if (changed) { send("isready"); waitFor("readyok", 3000) }
    }

    @Synchronized fun analyse(
        fen: String,
        depth: Int,
        multiPv: Int = 1,
        moveTimeMs: Int = 0
    ): List<EngineLine> {
        if (process?.isAlive != true && !start()) return emptyList()

        val safeDepth = depth.coerceIn(1, 18)
        val safeMoveTime = moveTimeMs.coerceIn(0, 15_000)
        configure(safeDepth, multiPv)
        send("position fen $fen")
        // UCI permits depth and movetime together; the engine stops when either limit is met.
        val goCommand = if (safeMoveTime > 0) {
            "go depth $safeDepth movetime $safeMoveTime"
        } else {
            "go depth $safeDepth"
        }
        send(goCommand)

        val lines = linkedMapOf<Int, EngineLine>()
        val waitBudget = if (safeMoveTime > 0) safeMoveTime + 2_500L else 12_000L
        val deadline = System.currentTimeMillis() + waitBudget
        while (System.currentTimeMillis() < deadline) {
            val line = input?.readLine() ?: break
            if (line.startsWith("info ") && line.contains(" pv ")) parseInfo(line)?.let { lines[it.rank] = it }
            if (line.startsWith("bestmove")) break
        }
        return lines.values.sortedBy { it.rank }
    }

    private fun parseInfo(line: String): EngineLine? {
        val t = line.split(" "); val pvAt = t.indexOf("pv"); if (pvAt < 0 || pvAt + 1 >= t.size) return null
        val multipv = t.indexOf("multipv").let { if (it >= 0 && it + 1 < t.size) t[it + 1].toIntOrNull() ?: 1 else 1 }
        val scoreAt = t.indexOf("score"); var cp: Int? = null; var mate: Int? = null
        if (scoreAt >= 0 && scoreAt + 2 < t.size) { if (t[scoreAt + 1] == "cp") cp = t[scoreAt + 2].toIntOrNull(); if (t[scoreAt + 1] == "mate") mate = t[scoreAt + 2].toIntOrNull() }
        return EngineLine(multipv, t[pvAt + 1], cp, mate, t.drop(pvAt + 1))
    }
    private fun send(command: String) { output?.apply { write(command); write("\n"); flush() } }
    private fun waitFor(token: String, timeoutMs: Long) { val until = System.currentTimeMillis() + timeoutMs; while (System.currentTimeMillis() < until) { if (input?.readLine()?.contains(token) == true) return } }
    fun stop() { try { send("quit"); process?.waitFor(300, TimeUnit.MILLISECONDS) } catch (_: Exception) {}; process?.destroy(); process=null; input=null; output=null; configuredMultiPv=-1; baseOptionsConfigured=false }
}
