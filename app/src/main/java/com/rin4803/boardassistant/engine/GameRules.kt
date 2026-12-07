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

    fun autoDetectEnabled(preferences: SharedPreferences): Boolean = false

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
            "กระดาน 8×8 ฝ่ายละ 8 ตัว: บังคับกิน, กินต่อเนื่อง, เบี้ยกินไปข้างหน้า และฮอสเดินทแยงได้ไกล",
            8
        )
    )

    /** This build is dedicated to Thai Makhos; legacy game preferences are ignored. */
    fun mode(preferences: SharedPreferences): String = MODE_CHECKERS

    fun variantId(preferences: SharedPreferences, gameMode: String = MODE_CHECKERS): String =
        CHECKERS_THAI

    fun selectedOption(preferences: SharedPreferences, gameMode: String = MODE_CHECKERS): RuleOption =
        checkersVariants.first()

    fun boardSize(preferences: SharedPreferences): Int = 8

    fun modeTitle(gameMode: String): String = "หมากฮอสไทย"

    fun supportsCurrentAnalysis(preferences: SharedPreferences): Boolean = false

    fun supportsCheckersAnalysis(preferences: SharedPreferences): Boolean = true

    fun analysisAvailability(preferences: SharedPreferences): String =
        "ระบบวิเคราะห์หมากฮอสไทยพร้อมใช้งานแบบออฟไลน์ • กระดาน 8×8 • บังคับกินและกินต่อเนื่อง"
}
