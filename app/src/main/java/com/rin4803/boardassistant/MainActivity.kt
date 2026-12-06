package com.rin4803.boardassistant

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.rin4803.boardassistant.engine.EnginePack
import com.rin4803.boardassistant.engine.GameRules
import com.rin4803.boardassistant.service.BoardOverlayService
import com.rin4803.boardassistant.service.FloatingMenuService
import com.rin4803.boardassistant.service.ForegroundAppService
import com.rin4803.boardassistant.capture.ScreenCaptureService
import com.rin4803.boardassistant.capture.BoardFrameProcessor
import java.util.Locale

/**
 * Simple home screen: one primary action, a compact permission summary,
 * selected game settings, and optional board diagnostics.
 */
class MainActivity : Activity() {
    private val analysisPrefs by lazy { getSharedPreferences("analysis_settings", MODE_PRIVATE) }
    private val floatingPrefs by lazy { getSharedPreferences("floating_menu", MODE_PRIVATE) }

    private lateinit var statusTitle: TextView
    private lateinit var statusSummary: TextView
    private lateinit var startButton: TextView
    private lateinit var permissionCard: LinearLayout
    private lateinit var permissionSummary: TextView
    private lateinit var permissionButton: TextView
    private lateinit var gameSummary: TextView
    private lateinit var boardCard: LinearLayout
    private lateinit var boardSummary: TextView
    private lateinit var boardDetails: TextView
    private lateinit var detailButton: TextView
    private lateinit var engineStatus: TextView
    private var receiverRegistered = false
    private var detailsExpanded = false
    private var foregroundAppLabel: String? = null
    @Volatile private var engineInstallStarted = false
    @Volatile private var engineReady = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ForegroundAppService.ACTION_FOREGROUND_APP -> {
                    foregroundAppLabel = intent.getStringExtra("label")
                    refreshHome()
                }
                ScreenCaptureService.ACTION_BOARD, BoardFrameProcessor.ACTION_BOARD -> updateBoardResult(intent)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        registerAppReceiver()
        refreshHome()

        refreshEngineAvailability()
    }

    override fun onResume() {
        super.onResume()
        if (::statusTitle.isInitialized) {
            refreshHome()
            refreshEngineAvailability()
        }
    }

    private fun registerAppReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(ForegroundAppService.ACTION_FOREGROUND_APP)
            addAction(ScreenCaptureService.ACTION_BOARD)
            addAction(BoardFrameProcessor.ACTION_BOARD)
        }
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(receiver, filter)
        }
        receiverRegistered = true
    }

    private fun buildUi() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(28))
            setBackgroundColor(0xFF10131B.toInt())
        }

        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        heading.addView(TextView(this).apply {
            text = "♞"
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = rounded(0xFF5745A5.toInt(), 0xFF9A88F0.toInt(), 18)
        }, LinearLayout.LayoutParams(dp(54), dp(54)))
        val titleColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        titleColumn.addView(TextView(this).apply {
            text = "BoardAssistant"
            textSize = 23f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        })
        titleColumn.addView(TextView(this).apply {
            text = "ผู้ช่วยอ่านกระดานแบบออฟไลน์"
            textSize = 13f
            setTextColor(0xFFB8BECC.toInt())
        })
        heading.addView(titleColumn, LinearLayout.LayoutParams(0, -2, 1f))
        page.addView(heading, sectionParams(0))

        val statusCard = card()
        statusCard.addView(sectionLabel("สถานะการใช้งาน"))
        statusTitle = TextView(this).apply {
            text = "ยังไม่ได้เริ่มอ่าน"
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(0, dp(5), 0, dp(3))
        }
        statusCard.addView(statusTitle)
        statusSummary = bodyText("เริ่มอ่านเพื่อค้นหากระดานในแอปที่เปิดอยู่")
        statusCard.addView(statusSummary)
        startButton = actionButton("เริ่มอ่านกระดาน", true) { handleMainAction() }
        statusCard.addView(startButton, LinearLayout.LayoutParams(-1, dp(54)).apply {
            topMargin = dp(16)
        })
        engineStatus = bodyText("กำลังตรวจสอบระบบวิเคราะห์...")
        engineStatus.setPadding(0, dp(10), 0, 0)
        statusCard.addView(engineStatus)
        page.addView(statusCard, sectionParams())

        permissionCard = card()
        permissionCard.addView(sectionLabel("การอนุญาต"))
        permissionSummary = bodyText("")
        permissionCard.addView(permissionSummary)
        permissionButton = actionButton("ตรวจสอบสิทธิ์", false) { openNextPermissionSetting() }
        permissionCard.addView(permissionButton, LinearLayout.LayoutParams(-1, dp(46)).apply {
            topMargin = dp(12)
        })
        page.addView(permissionCard, sectionParams())

        val gameCard = card()
        gameCard.addView(sectionLabel("เกมที่เลือก"))
        gameSummary = TextView(this).apply {
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        gameCard.addView(gameSummary)
        gameCard.addView(actionButton("ตั้งค่าเกมและการแสดงผล", false) {
            startActivity(Intent(this, EngineSettingsActivity::class.java))
        }, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(12) })
        page.addView(gameCard, sectionParams())

        boardCard = card().apply { visibility = View.GONE }
        boardCard.addView(sectionLabel("ผลการอ่านกระดาน"))
        boardSummary = TextView(this).apply {
            text = "กำลังรอการตรวจพบกระดาน"
            textSize = 15f
            setTextColor(Color.WHITE)
        }
        boardCard.addView(boardSummary)
        detailButton = actionButton("ดูรายละเอียด", false) {
            detailsExpanded = !detailsExpanded
            boardDetails.visibility = if (detailsExpanded) View.VISIBLE else View.GONE
            detailButton.text = if (detailsExpanded) "ซ่อนรายละเอียด" else "รายละเอียดเพิ่มเติม"
        }
        boardCard.addView(detailButton, LinearLayout.LayoutParams(-1, dp(42)).apply {
            topMargin = dp(10)
        })
        boardDetails = TextView(this).apply {
            text = "ข้อมูลตำแหน่งหมากจะแสดงที่นี่"
            textSize = 12f
            setTextColor(0xFFC6CCDA.toInt())
            setTextIsSelectable(true)
            setPadding(0, dp(12), 0, 0)
            visibility = View.GONE
        }
        boardCard.addView(boardDetails)
        page.addView(boardCard, sectionParams())

        val footer = bodyText("BoardAssistant อ่านหน้าจอและแสดงคำแนะนำเท่านั้น ไม่แตะหรือเดินหมากแทนผู้เล่น")
        footer.gravity = Gravity.CENTER
        footer.textSize = 12f
        footer.setPadding(dp(8), dp(4), dp(8), dp(8))
        page.addView(footer)

        setContentView(ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(page)
        })
    }

    private fun updateBoardResult(intent: Intent) {
        boardCard.visibility = View.VISIBLE
        val size = intent.getIntExtra("size", 0)
        val complete = intent.getBooleanExtra("piecesComplete", false)
        val unknown = intent.getIntExtra("unknownSquares", 0)
        val confidence = intent.getFloatExtra("piecesConfidence", 0f)
        val analysis = intent.getStringExtra("analysisStatus").orEmpty()
        boardSummary.text = when {
            analysis.contains("หยุดอ่าน") -> "หยุดอ่านหน้าจอแล้ว"
            size > 0 && complete -> "พบกระดาน ${size}×${size} • อ่านตัวหมากครบ"
            size > 0 -> "พบกระดาน ${size}×${size} • ยังมีช่องที่อ่านไม่ได้ ${unknown} ช่อง"
            analysis.isNotBlank() -> analysis
            else -> "ยังไม่พบกระดาน"
        }

        val mode = intent.getStringExtra("gameMode").orEmpty()
        val gameTitle = if (mode == GameRules.MODE_CHECKERS) "หมากฮอส" else "หมากรุก"
        val ruleLabel = intent.getStringExtra("ruleLabel").orEmpty()
        boardDetails.text = buildString {
            append(gameTitle)
            if (ruleLabel.isNotBlank()) append(" • ").append(ruleLabel)
            append('\n')
            append("สถานะ: ").append(analysis).append('\n')
            append("ขนาดกระดาน: ").append(size).append("×").append(size).append('\n')
            append("เฟรมภาพนิ่ง: ").append(intent.getIntExtra("stableFrames", 0)).append('\n')
            if (complete) {
                append("อ่านตัวหมากครบ • ความมั่นใจ ")
                    .append(String.format(Locale.getDefault(), "%.0f", confidence * 100f))
                    .append("%\n")
            } else {
                append("ช่องที่ยังอ่านไม่ได้: ").append(unknown).append('\n')
            }
            val readerSource = intent.getStringExtra("readerSource").orEmpty()
            append("แหล่งอ่าน: ").append(
                when (readerSource) {
                    "accessibility-fen" -> "Accessibility / FEN"
                    "accessibility-squares" -> "Accessibility / ช่องกระดาน"
                    "screenshot-template" -> "Screenshot / Template"
                    else -> readerSource.ifBlank { "ยังไม่ทราบ" }
                }
            ).append('\n')
            val readerPackage = intent.getStringExtra("readerPackage").orEmpty()
            if (readerPackage.isNotBlank()) append("เกม: ").append(readerPackage).append('\n')
            append("มุมมองกระดาน: ").append(if (intent.getBooleanExtra("boardFlipped", false)) "กลับด้าน" else "ปกติ").append('\n')
            append("FEN: ").append(intent.getStringExtra("fen").orEmpty()).append('\n')
            append("ตำแหน่งหมาก: ").append(intent.getStringExtra("pieces").orEmpty()).append('\n')
            append("กริด: ").append(intent.getStringExtra("grid").orEmpty())
        }
    }

    private fun refreshEngineAvailability() {
        if (!::engineStatus.isInitialized) return
        if (!GameRules.supportsCurrentAnalysis(analysisPrefs)) {
            engineStatus.text = "ระบบวิเคราะห์พร้อมเมื่อเลือกหมากรุกสากล"
            return
        }
        if (engineReady) { engineStatus.text = "ระบบวิเคราะห์พร้อมใช้งาน"; return }
        if (engineInstallStarted) { engineStatus.text = "กำลังเตรียมระบบวิเคราะห์…"; return }
        engineInstallStarted = true
        engineStatus.text = "กำลังเตรียมระบบวิเคราะห์…"
        Thread {
            val installed = runCatching { EnginePack.installStockfish(applicationContext) }.getOrNull()
            engineReady = installed != null
            runOnUiThread {
                if (!isFinishing && ::engineStatus.isInitialized && GameRules.supportsCurrentAnalysis(analysisPrefs)) {
                    engineStatus.text = if (engineReady) "ระบบวิเคราะห์พร้อมใช้งาน" else "เตรียมระบบวิเคราะห์ไม่สำเร็จ • ตรวจสอบพื้นที่ว่าง"
                }
            }
        }.apply { name = "BoardAssistantEngineSetup"; isDaemon = true }.start()
    }
    private fun handleMainAction() {
        val active = floatingPrefs.getBoolean("assistant_active", false) || floatingPrefs.getBoolean("capture_active", false)
        val scanning = floatingPrefs.getBoolean("scan_on", true)

        if (!active) {
            if (!Settings.canDrawOverlays(this)) {
                openNextPermissionSetting()
                Toast.makeText(this, "อนุญาตให้แสดงเมนูลอยก่อนเริ่มใช้งาน", Toast.LENGTH_LONG).show()
                return
            }
            if (!isAccessibilityEnabled()) {
                openNextPermissionSetting()
                Toast.makeText(this, "เปิด BoardAssistant ในรายการ Accessibility แล้วกลับมากดเริ่มอีกครั้ง", Toast.LENGTH_LONG).show()
                return
            }
            floatingPrefs.edit()
                .putBoolean("scan_on", true)
                .putBoolean("assistant_active", true)
                .apply()
            try {
                startForegroundService(Intent(this, FloatingMenuService::class.java))
                startService(Intent(this, BoardOverlayService::class.java))
                Toast.makeText(this, "เริ่มอ่านกระดานแล้ว", Toast.LENGTH_SHORT).show()
            } catch (_: Exception) {
                floatingPrefs.edit().putBoolean("assistant_active", false).apply()
                Toast.makeText(this, "เริ่มบริการไม่สำเร็จ • ตรวจสอบสิทธิ์เมนูลอย", Toast.LENGTH_LONG).show()
            }
        } else {
            val next = !scanning
            floatingPrefs.edit().putBoolean("scan_on", next).apply()
            sendBroadcast(
                Intent(FloatingMenuService.ACTION_SCAN)
                    .setPackage(packageName)
                    .putExtra("enabled", next)
            )
        }
        refreshHome()
    }

    private fun openNextPermissionSetting() {
        when {
            !Settings.canDrawOverlays(this) -> {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        android.net.Uri.parse("package:$packageName")
                    )
                )
            }
            !isAccessibilityEnabled() -> startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            else -> Toast.makeText(this, "สิทธิ์ที่จำเป็นพร้อมแล้ว", Toast.LENGTH_SHORT).show()
        }
    }

    private fun isAccessibilityEnabled(): Boolean {
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        return enabled.split(':').mapNotNull { ComponentName.unflattenFromString(it) }.any {
            it.packageName == packageName && it.className == ForegroundAppService::class.java.name
        }
    }

    private fun refreshHome() {
        val captureActive = floatingPrefs.getBoolean("capture_active", false)
        val active = floatingPrefs.getBoolean("assistant_active", false) || captureActive
        val scanning = floatingPrefs.getBoolean("scan_on", true)
        statusTitle.text = when {
            !active -> "ยังไม่ได้เริ่มอ่าน"
            scanning -> "กำลังอ่านหน้าจอ"
            else -> "หยุดอ่านชั่วคราว"
        }
        statusSummary.text = when {
            !Settings.canDrawOverlays(this) -> "ต้องอนุญาตให้แสดงเมนูลอยก่อน"
            !captureActive && !isAccessibilityEnabled() -> "ต้องเปิด Accessibility เพื่ออ่านหน้าจอ"
            captureActive && scanning -> "กำลังอ่านหน้าจอผ่าน Screen Capture"
            foregroundAppLabel != null && active && scanning -> "กำลังติดตาม ${foregroundAppLabel}"
            active && scanning -> "เปิดแอปหมากรุกหรือหมากฮอสเพื่อค้นหากระดาน"
            active -> "การอ่านถูกพักไว้ แตะปุ่มด้านล่างเพื่ออ่านต่อ"
            else -> "เริ่มอ่านเพื่อค้นหากระดานในแอปที่เปิดอยู่"
        }
        startButton.text = when {
            !active -> "เริ่มอ่านกระดาน"
            scanning -> "หยุดอ่านชั่วคราว"
            else -> "อ่านกระดานต่อ"
        }
        permissionSummary.text = buildString {
            append("แสดงทับแอปอื่น: ")
            append(if (Settings.canDrawOverlays(this@MainActivity)) "อนุญาตแล้ว" else "ยังไม่ได้อนุญาต")
            append('\n')
            append("อ่านหน้าจอ: ")
            append(
                when {
                    isAccessibilityEnabled() -> "เปิดใช้งานแล้ว"
                    floatingPrefs.getBoolean("capture_active", false) -> "กำลังใช้ Screen Capture"
                    else -> "ยังไม่ได้เปิด"
                }
            )
        }
        permissionButton.text = when {
            !Settings.canDrawOverlays(this) -> "อนุญาตเมนูลอย"
            !isAccessibilityEnabled() && !floatingPrefs.getBoolean("capture_active", false) -> "เปิดสิทธิ์อ่านหน้าจอ"
            else -> "ตรวจสอบสิทธิ์แล้ว"
        }
        permissionCard.visibility = if (Settings.canDrawOverlays(this) && (isAccessibilityEnabled() || floatingPrefs.getBoolean("capture_active", false))) View.GONE else View.VISIBLE

        val mode = GameRules.mode(analysisPrefs)
        val rule = GameRules.selectedOption(analysisPrefs, mode)
        gameSummary.text = "${GameRules.modeTitle(mode)}\n${rule.title}"
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(17), dp(15), dp(17), dp(16))
        background = rounded(0xFF1B202B.toInt(), 0xFF303746.toInt(), 18)
    }

    private fun sectionLabel(value: String) = TextView(this).apply {
        text = value
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(0xFFABB4C5.toInt())
        setPadding(0, 0, 0, dp(8))
    }

    private fun bodyText(value: String) = TextView(this).apply {
        text = value
        textSize = 13f
        setTextColor(0xFFCBD2DF.toInt())
    }

    private fun actionButton(label: String, primary: Boolean, action: () -> Unit) =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = rounded(
                if (primary) 0xFF6955C5.toInt() else 0xFF30394A.toInt(),
                if (primary) 0xFF9D8CF0.toInt() else 0xFF465165.toInt(),
                14
            )
            setOnClickListener { action() }
        }

    private fun sectionParams(top: Int = 14) = LinearLayout.LayoutParams(-1, -2).apply {
        topMargin = dp(top)
    }

    private fun rounded(color: Int, stroke: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        if (receiverRegistered) {
            try {
                unregisterReceiver(receiver)
            } catch (_: IllegalArgumentException) {
                // Receiver may already have been removed by the system.
            }
            receiverRegistered = false
        }
        super.onDestroy()
    }
}
