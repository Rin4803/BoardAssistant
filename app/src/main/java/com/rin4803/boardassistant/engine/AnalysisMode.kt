package com.rin4803.boardassistant.engine

/**
 * Analysis presets for local, read-only assistance in Chess.com bot games.
 * These settings only control how long the local engine thinks; they never play a move.
 */
object AnalysisMode {
    const val KEY = "analysis_mode"
    const val DEFAULT_ID = "normal"
    const val CUSTOM_ID = "custom"

    data class Profile(
        val id: String,
        val label: String,
        val description: String,
        val depth: Int,
        val multiPv: Int,
        val moveTimeMs: Int
    )

    val profiles = listOf(
        Profile(
            id = "normal",
            label = "Normal",
            description = "วิเคราะห์มาตรฐาน เหมาะกับการใช้งานทั่วไป ใช้เวลาคิดประมาณ 1 วินาทีต่อรอบ",
            depth = 9,
            multiPv = 1,
            moveTimeMs = 1_000
        ),
        Profile(
            id = "strong",
            label = "Strong",
            description = "เพิ่มความลึกและแสดงตัวเลือกมากขึ้น เหมาะกับตำแหน่งที่ต้องคิดหลายทาง",
            depth = 14,
            multiPv = 2,
            moveTimeMs = 2_500
        ),
        Profile(
            id = "brilliant",
            label = "Brilliant",
            description = "วิเคราะห์เชิงลึก พร้อมตัวเลือกสูงสุด 3 แนว ใช้แบตเตอรี่และเวลาประมวลผลมากกว่า",
            depth = 18,
            multiPv = 3,
            moveTimeMs = 5_500
        ),
        Profile(
            id = "bullet_brilliant",
            label = "Bullet Brilliant",
            description = "โหมดตอบสนองเร็ว ลดเวลาคิดและเหลือแนวหลักเดียว เหมาะกับเกมเวลาสั้น",
            depth = 12,
            multiPv = 1,
            moveTimeMs = 700
        ),
        Profile(
            id = CUSTOM_ID,
            label = "กำหนดเอง",
            description = "ใช้ระดับความลึกจากตัวเลื่อนและจำนวนแนวจากตัวเลือกแสดง 3 ตาที่ดีที่สุด",
            depth = 18,
            multiPv = 1,
            moveTimeMs = 5_000
        )
    )

    fun forId(id: String?): Profile =
        profiles.firstOrNull { it.id == id } ?: profiles.first { it.id == DEFAULT_ID }
}
