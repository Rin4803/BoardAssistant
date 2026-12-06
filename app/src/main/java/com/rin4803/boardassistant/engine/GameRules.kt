package com.rin4803.boardassistant.engine

import android.content.SharedPreferences

/**
 * Persisted game/rule selection shared by the floating menu, capture pipeline and settings UI.
 * Recognition/engine support is deliberately reported separately from a selectable ruleset.
 */
object GameRules {
    const val MODE_CHESS = "chess"
    const val MODE_CHECKERS = "checkers"

    const val CHESS_INTERNATIONAL = "international"
    const val CHESS_THAI = "thai"
    const val CHESS_960 = "chess960"

    const val CHECKERS_THAI = "thai"
    const val CHECKERS_ENGLISH = "english"
    const val CHECKERS_INTERNATIONAL = "international"

    const val KEY_GAME_MODE = "game_mode"
    const val KEY_CHESS_VARIANT = "chess_variant"
    const val KEY_CHECKERS_VARIANT = "checkers_variant"
    const val KEY_AUTO_DETECT_GAME = "auto_detect_game"

    fun autoDetectEnabled(preferences: SharedPreferences): Boolean =
        preferences.getBoolean(KEY_AUTO_DETECT_GAME, false)

    data class RuleOption(
        val id: String,
        val title: String,
        val description: String,
        val boardSize: Int
    )

    val chessVariants = listOf(
        RuleOption(
            CHESS_INTERNATIONAL,
            "หมากรุกสากล",
            "กติกา FIDE: เข้าป้อม, en passant และเลื่อนเบี้ยได้",
            8
        ),
        RuleOption(
            CHESS_THAI,
            "หมากรุกไทย",
            "กติกาหมากรุกไทย: รูปแบบการเดินและการเลื่อนเบี้ยแตกต่างจากหมากรุกสากล",
            8
        ),
        RuleOption(
            CHESS_960,
            "Chess960 (Fischer Random)",
            "ตำแหน่งเริ่มต้นของตัวหลังสุ่มตามกติกา Chess960",
            8
        )
    )

    val checkersVariants = listOf(
        RuleOption(
            CHECKERS_THAI,
            "หมากฮอสไทย",
            "กระดาน 8×8 ฝ่ายละ 8 ตัว: บังคับกิน, กินต่อเนื่อง และฮอสเดินทแยงได้ไกล",
            8
        ),
        RuleOption(
            CHECKERS_ENGLISH,
            "English / American Checkers",
            "กระดาน 8×8 ฝ่ายละ 12 ตัว: เบี้ยเดินและกินไปข้างหน้า ฮอสเดินครั้งละ 1 ช่อง",
            8
        ),
        RuleOption(
            CHECKERS_INTERNATIONAL,
            "International Draughts",
            "กระดาน 10×10 ฝ่ายละ 20 ตัว: เบี้ยกินหน้าและหลัง, ฮอสบิน และต้องเลือกทางกินมากที่สุด",
            10
        )
    )

    fun mode(preferences: SharedPreferences): String =
        preferences.getString(KEY_GAME_MODE, MODE_CHESS)
            ?.takeIf { it == MODE_CHESS || it == MODE_CHECKERS }
            ?: MODE_CHESS

    fun variantId(preferences: SharedPreferences, gameMode: String = mode(preferences)): String {
        return if (gameMode == MODE_CHECKERS) {
            preferences.getString(KEY_CHECKERS_VARIANT, CHECKERS_THAI)
                ?.takeIf { id -> checkersVariants.any { it.id == id } }
                ?: CHECKERS_THAI
        } else {
            preferences.getString(KEY_CHESS_VARIANT, CHESS_INTERNATIONAL)
                ?.takeIf { id -> chessVariants.any { it.id == id } }
                ?: CHESS_INTERNATIONAL
        }
    }

    fun selectedOption(preferences: SharedPreferences, gameMode: String = mode(preferences)): RuleOption {
        val options = if (gameMode == MODE_CHECKERS) checkersVariants else chessVariants
        val id = variantId(preferences, gameMode)
        return options.firstOrNull { it.id == id } ?: options.first()
    }

    fun boardSize(preferences: SharedPreferences): Int =
        selectedOption(preferences).boardSize

    fun modeTitle(gameMode: String): String =
        if (gameMode == MODE_CHECKERS) "หมากฮอส" else "หมากรุก"

    /**
     * This app currently has a chess-only piece recognizer and Stockfish chess engine.
     * Returning false prevents checkers/Thai chess/Chess960 from being sent as standard chess.
     */
    fun supportsCurrentAnalysis(preferences: SharedPreferences): Boolean {
        return mode(preferences) == MODE_CHESS &&
            variantId(preferences, MODE_CHESS) == CHESS_INTERNATIONAL
    }

    fun supportsCheckersAnalysis(preferences: SharedPreferences): Boolean =
        mode(preferences) == MODE_CHECKERS &&
            checkersVariants.any { it.id == variantId(preferences, MODE_CHECKERS) }

    fun analysisAvailability(preferences: SharedPreferences): String {
        val gameMode = mode(preferences)
        val option = selectedOption(preferences, gameMode)
        if (autoDetectEnabled(preferences)) {
            return "ตรวจจับเกมอัตโนมัติจาก Accessibility • หมากรุกสากลและหมากฮอสมี Engine • หมากรุกไทย/Chess960 ยังไม่รองรับ"
        }
        return when {
            supportsCurrentAnalysis(preferences) ->
                "Stockfish พร้อมวิเคราะห์หมากรุกสากล • อ่านจาก Accessibility หรือภาพ Chess.com"
            supportsCheckersAnalysis(preferences) ->
                "พร้อมอ่านและวิเคราะห์หมากฮอส ${option.title} แบบออฟไลน์ • ลูกศรแสดงตาเดินที่แนะนำ"
            else ->
                "เลือกแล้ว: ${modeTitle(gameMode)} / ${option.title} — ระบบวิเคราะห์กติกานี้ยังอยู่ระหว่างพัฒนา"
        }
    }
}
