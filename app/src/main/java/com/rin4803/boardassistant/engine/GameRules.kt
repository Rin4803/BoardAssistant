package com.rin4803.boardassistant.engine

import android.content.SharedPreferences

/** The product is intentionally limited to Thai Makhos; legacy chess keys are ignored. */
object GameRules {
    const val MODE_CHESS = "chess" // Legacy constant retained for old callers/config migration.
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

    data class RuleOption(val id: String, val title: String, val description: String, val boardSize: Int)

    val chessVariants = listOf(
        RuleOption(CHESS_INTERNATIONAL, "หมากรุกสากล", "Legacy option", 8),
        RuleOption(CHESS_THAI, "หมากรุกไทย", "Legacy option", 8),
        RuleOption(CHESS_960, "Chess960", "Legacy option", 8)
    )

    val thaiCheckers = RuleOption(
        CHECKERS_THAI,
        "หมากฮอสไทย",
        "กระดาน 8×8 ฝ่ายละ 8 ตัว • เบี้ยเดินและกินไปข้างหน้า • บังคับกินและกินต่อ • ฮอสบินทแยงได้ไกล",
        8
    )
    val checkersVariants = listOf(thaiCheckers)

    fun mode(@Suppress("UNUSED_PARAMETER") preferences: SharedPreferences): String = MODE_CHECKERS
    fun variantId(
        @Suppress("UNUSED_PARAMETER") preferences: SharedPreferences,
        @Suppress("UNUSED_PARAMETER") gameMode: String = MODE_CHECKERS
    ): String = CHECKERS_THAI
    fun selectedOption(
        @Suppress("UNUSED_PARAMETER") preferences: SharedPreferences,
        @Suppress("UNUSED_PARAMETER") gameMode: String = MODE_CHECKERS
    ): RuleOption = thaiCheckers
    fun boardSize(@Suppress("UNUSED_PARAMETER") preferences: SharedPreferences): Int = 8
    fun modeTitle(@Suppress("UNUSED_PARAMETER") gameMode: String = MODE_CHECKERS): String = "หมากฮอสไทย"
    fun supportsCurrentAnalysis(@Suppress("UNUSED_PARAMETER") preferences: SharedPreferences): Boolean = true
    fun analysisAvailability(@Suppress("UNUSED_PARAMETER") preferences: SharedPreferences): String =
        "ใช้โมเดลอ่านกระดานหมากฮอสไทย 8×8 และ Engine กติกาหมากฮอสไทยแบบออฟไลน์"
}
