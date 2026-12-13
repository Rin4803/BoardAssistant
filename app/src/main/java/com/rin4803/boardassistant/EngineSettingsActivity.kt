package com.rin4803.boardassistant

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.rin4803.boardassistant.capture.ScreenCaptureService
import com.rin4803.boardassistant.engine.GameRules
import com.rin4803.boardassistant.engine.AnalysisMode
import com.rin4803.boardassistant.service.BoardOverlayService
import com.rin4803.boardassistant.service.FloatingMenuService

/**
 * Settings are grouped into expandable sections so everyday use stays simple.
 * Existing preference keys are preserved for compatibility with saved settings.
 */
class EngineSettingsActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("analysis_settings", MODE_PRIVATE) }
    private val floatingPrefs by lazy { getSharedPreferences("floating_menu", MODE_PRIVATE) }

    private val backgroundColor = 0xFF10131B.toInt()
    private val panelColor = 0xFF1B202B.toInt()
    private val selectedColor = 0xFF6955C5.toInt()
    private val textColor = 0xFFF7F8FC.toInt()
    private val mutedColor = 0xFFB8C0CE.toInt()

    private lateinit var chessRuleSection: LinearLayout
    private lateinit var checkersRuleSection: LinearLayout
    private lateinit var analysisSection: LinearLayout
    private lateinit var displaySection: LinearLayout
    private lateinit var advancedSection: LinearLayout
    private lateinit var analysisHeader: TextView
    private lateinit var displayHeader: TextView
    private lateinit var advancedHeader: TextView
    private lateinit var availability: TextView
    private lateinit var chessDescription: TextView
    private lateinit var checkersDescription: TextView

    private var analysisExpanded = false
    private var displayExpanded = false
    private var advancedExpanded = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "ตั้งค่า"
        build()
    }

    private fun build() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(22), dp(20), dp(28))
            setBackgroundColor(backgroundColor)
        }

        page.addView(TextView(this).apply {
            text = "ตั้งค่า"
            textSize = 27f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(textColor)
        })
        page.addView(description("เลือกเกมและกติกาก่อน ส่วนการปรับแต่งอื่นอยู่ในหมวดด้านล่าง"))

        val gameCard = card().apply {
            addView(sectionTitle("เกมที่กำลังเล่น"))
            val gameOptions = listOf(
                "chess" to "หมากรุก",
                "checkers" to "หมากฮอส"
            )
            val savedMode = GameRules.mode(prefs)
            addSpinner(
                this,
                gameOptions.map { it.second },
                gameOptions.indexOfFirst { it.first == savedMode }.coerceAtLeast(0)
            ) { index ->
                prefs.edit().putString(GameRules.KEY_GAME_MODE, gameOptions[index].first).apply()
                refreshSections()
            }

            chessRuleSection = LinearLayout(this@EngineSettingsActivity).apply {
                orientation = LinearLayout.VERTICAL
            }
            addView(chessRuleSection)
            addView(checkersRuleSectionPlaceholder())

            addSectionTitle(chessRuleSection, "กติกาหมากรุก")
            val chessVariant = GameRules.variantId(prefs, GameRules.MODE_CHESS)
            addSpinner(
                chessRuleSection,
                GameRules.chessVariants.map { it.title },
                GameRules.chessVariants.indexOfFirst { it.id == chessVariant }.coerceAtLeast(0)
            ) { index ->
                prefs.edit().putString(GameRules.KEY_CHESS_VARIANT, GameRules.chessVariants[index].id).apply()
                refreshSections()
            }
            chessDescription = addDescription(
                chessRuleSection,
                GameRules.chessVariants.first { it.id == chessVariant }.description
            )

            addSectionTitle(checkersRuleSection, "กติกาหมากฮอส")
            val checkersVariant = GameRules.variantId(prefs, GameRules.MODE_CHECKERS)
            addSpinner(
                checkersRuleSection,
                GameRules.checkersVariants.map { it.title },
                GameRules.checkersVariants.indexOfFirst { it.id == checkersVariant }.coerceAtLeast(0)
            ) { index ->
                prefs.edit().putString(GameRules.KEY_CHECKERS_VARIANT, GameRules.checkersVariants[index].id).apply()
                refreshSections()
            }
            checkersDescription = addDescription(
                checkersRuleSection,
                GameRules.checkersVariants.first { it.id == checkersVariant }.description
            )
        }
        page.addView(gameCard, sectionParams())

        availability = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFFFD891.toInt())
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(0xFF352B28.toInt(), 14)
        }
        page.addView(availability, sectionParams(10))

        analysisHeader = expandableHeader(
            "การวิเคราะห์",
            "ตั้งค่าความละเอียดและฝั่งที่เล่น",
            false
        ) {
            analysisExpanded = !analysisExpanded
            refreshSections()
        }
        page.addView(analysisHeader, sectionParams())

        analysisSection = card()
        analysisSection.addView(description("ปรับเฉพาะเมื่อจำเป็น ค่าเริ่มต้นเหมาะกับการใช้งานทั่วไป"))
        analysisSection.addView(sectionTitle("โหมดวิเคราะห์"))
        val savedMode = AnalysisMode.forId(
            prefs.getString(AnalysisMode.KEY, AnalysisMode.DEFAULT_ID)
        )
        val modeDescription = description(savedMode.description)
        addSpinner(
            analysisSection,
            AnalysisMode.profiles.map { it.label },
            AnalysisMode.profiles.indexOfFirst { it.id == savedMode.id }.coerceAtLeast(0)
        ) { index ->
            val selected = AnalysisMode.profiles[index]
            prefs.edit().putString(AnalysisMode.KEY, selected.id).apply()
            modeDescription.text = selected.description
        }
        analysisSection.addView(modeDescription)
        analysisSection.addView(description(
            "Normal ใช้ทรัพยากรน้อย, Strong เพิ่มเวลาคิดและตัวเลือก, Brilliant เน้นวิเคราะห์ลึก, " +
                "Bullet Brilliant ลดเวลารอสำหรับเกมเร็ว ส่วนกำหนดเองใช้ตัวเลื่อนด้านล่าง"
        ))
        analysisSection.addView(sectionTitle("ความละเอียดการวิเคราะห์"))
        analysisSection.addView(description(
            "ตัวเลื่อนระดับความลึกและตัวเลือก 3 แนวจะมีผลเมื่อเลือกโหมดกำหนดเองเท่านั้น"
        ))
        val depthLabel = TextView(this).apply {
            textSize = 14f
            setTextColor(textColor)
        }
        val savedDepth = prefs.getInt("depth", 18).coerceIn(1, 18)
        depthLabel.text = "ระดับ $savedDepth"
        analysisSection.addView(depthLabel)
        analysisSection.addView(SeekBar(this).apply {
            max = 17
            progress = savedDepth - 1
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = progress + 1
                    depthLabel.text = "ระดับ $value"
                    if (fromUser) prefs.edit().putInt("depth", value).apply()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        })
        analysisSection.addView(sectionTitle("ฝั่งที่ฉันเล่น"))
        val sideOptions = listOf(
            "auto" to "อัตโนมัติ",
            "white" to "ขาว",
            "black" to "ดำ"
        )
        val savedSide = prefs.getString("player_side", "auto")
        addSpinner(
            analysisSection,
            sideOptions.map { it.second },
            sideOptions.indexOfFirst { it.first == savedSide }.coerceAtLeast(0)
        ) { index ->
            prefs.edit().putString("player_side", sideOptions[index].first).apply()
        }
        analysisSection.addView(sectionTitle("ตาที่ถึงคิวเดิน"))
        val turnOptions = listOf("auto" to "อัตโนมัติ (เริ่มตามฝั่งที่เล่น)", "white" to "ฝ่ายขาว", "black" to "ฝ่ายดำ")
        val savedTurn = prefs.getString("side_to_move", "auto")
        addSpinner(analysisSection, turnOptions.map { it.second }, turnOptions.indexOfFirst { it.first == savedTurn }.coerceAtLeast(0)) { index ->
            prefs.edit().putString("side_to_move", turnOptions[index].first).apply()
        }
        analysisSection.addView(option("แสดงตัวเลือก 3 ตาที่ดีที่สุด", "top3", false))
        page.addView(analysisSection, sectionParams(8))

        displayHeader = expandableHeader(
            "การแสดงผล",
            "ลูกศร ตัวหมาก และการอ่านกระดาน",
            false
        ) {
            displayExpanded = !displayExpanded
            refreshSections()
        }
        page.addView(displayHeader, sectionParams())

        displaySection = card()
        displaySection.addView(description("เริ่มหรือหยุดอ่านได้จากปุ่มหลักบนหน้าแรกหรือเมนูลอย"))
        displaySection.addView(option("แสดงลูกศรคำแนะนำ", "arrows_on", true, floatingPrefs))
        displaySection.addView(option("แสดงสัญลักษณ์ตัวหมาก", "pieces_on", true, floatingPrefs))
        displaySection.addView(option("แสดงคำแนะนำเฉพาะตาของเรา", "our_side_only", true))
        page.addView(displaySection, sectionParams(8))

        advancedHeader = expandableHeader(
            "ตัวเลือกเพิ่มเติม",
            "การจับภาพสำรองและการจัดการเมนูลอย",
            false
        ) {
            advancedExpanded = !advancedExpanded
            refreshSections()
        }
        page.addView(advancedHeader, sectionParams())

        advancedSection = card()
        advancedSection.addView(description(
            "โหมดสำรองใช้การจับภาพหน้าจอของ Android และต้องอนุญาตทุกครั้งที่เริ่มใช้งาน"
        ))
        advancedSection.addView(actionButton("เริ่มอ่านด้วย Screen Capture สำรอง") {
            requestCapture()
        })
        advancedSection.addView(actionButton("คืนค่าตำแหน่งเมนูลอย") {
            sendBroadcast(Intent(FloatingMenuService.ACTION_RESET_POSITIONS).setPackage(packageName))
            Toast.makeText(this, "คืนค่าตำแหน่งเมนูลอยแล้ว", Toast.LENGTH_SHORT).show()
        })
        advancedSection.addView(actionButton("หยุดบริการทั้งหมด") {
            floatingPrefs.edit().putBoolean("scan_on", false).apply()
            sendBroadcast(
                Intent(FloatingMenuService.ACTION_SCAN)
                    .setPackage(packageName)
                    .putExtra("enabled", false)
            )
            stopService(Intent(this, ScreenCaptureService::class.java))
            stopService(Intent(this, FloatingMenuService::class.java))
            stopService(Intent(this, BoardOverlayService::class.java))
            Toast.makeText(this, "หยุดบริการแล้ว", Toast.LENGTH_SHORT).show()
        })
        page.addView(advancedSection, sectionParams(8))

        page.addView(actionButton("เสร็จสิ้น", selected = true) { finish() }, sectionParams(18))

        setContentView(ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(page)
        })
        refreshSections()
    }

    private fun checkersRuleSectionPlaceholder(): View {
        checkersRuleSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        return checkersRuleSection
    }

    private fun refreshSections() {
        if (
            !::availability.isInitialized ||
            !::analysisHeader.isInitialized ||
            !::displayHeader.isInitialized ||
            !::advancedHeader.isInitialized
        ) return

        val mode = GameRules.mode(prefs)
        chessRuleSection.visibility = if (mode == GameRules.MODE_CHESS) View.VISIBLE else View.GONE
        checkersRuleSection.visibility = if (mode == GameRules.MODE_CHECKERS) View.VISIBLE else View.GONE
        chessDescription.text = GameRules.selectedOption(prefs, GameRules.MODE_CHESS).description
        checkersDescription.text = GameRules.selectedOption(prefs, GameRules.MODE_CHECKERS).description

        val supported = GameRules.supportsCurrentAnalysis(prefs)
        availability.text = GameRules.analysisAvailability(prefs)
        availability.setTextColor(if (supported) 0xFF9EE7BC.toInt() else 0xFFFFD891.toInt())
        availability.background = rounded(if (supported) 0xFF1D392F.toInt() else 0xFF352B28.toInt(), 14)

        analysisHeader.visibility = if (supported) View.VISIBLE else View.GONE
        analysisSection.visibility = if (supported && analysisExpanded) View.VISIBLE else View.GONE
        analysisHeader.text = expandableText(
            "การวิเคราะห์",
            "ตั้งค่าความละเอียดและฝั่งที่เล่น",
            analysisExpanded
        )
        displaySection.visibility = if (displayExpanded) View.VISIBLE else View.GONE
        displayHeader.text = expandableText("การแสดงผล", "ลูกศร ตัวหมาก และการอ่านกระดาน", displayExpanded)
        advancedSection.visibility = if (advancedExpanded) View.VISIBLE else View.GONE
        advancedHeader.text = expandableText(
            "ตัวเลือกเพิ่มเติม",
            "การจับภาพสำรองและการจัดการเมนูลอย",
            advancedExpanded
        )
    }

    private fun expandableHeader(
        title: String,
        subtitle: String,
        expanded: Boolean,
        onClick: () -> Unit
    ) = TextView(this).apply {
        text = expandableText(title, subtitle, expanded)
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(textColor)
        setPadding(dp(16), dp(15), dp(16), dp(15))
        background = rounded(panelColor, 16)
        setOnClickListener { onClick() }
    }

    private fun expandableText(title: String, subtitle: String, expanded: Boolean) =
        "$title  ${if (expanded) "⌃" else "⌄"}\n$subtitle"

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(13), dp(16), dp(15))
        background = rounded(panelColor, 18)
    }

    private fun sectionTitle(value: String) = TextView(this).apply {
        text = value
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(textColor)
        setPadding(0, dp(8), 0, dp(6))
    }

    private fun addSectionTitle(parent: LinearLayout, value: String) {
        parent.addView(sectionTitle(value))
    }

    private fun description(value: String) = TextView(this).apply {
        text = value
        textSize = 13f
        setTextColor(mutedColor)
        setPadding(0, dp(4), 0, dp(9))
    }

    private fun addDescription(parent: LinearLayout, value: String): TextView {
        val view = description(value)
        parent.addView(view)
        return view
    }

    private fun addSpinner(
        parent: LinearLayout,
        labels: List<String>,
        selectedIndex: Int,
        onSelected: (Int) -> Unit
    ): Spinner {
        val spinner = Spinner(this)
        spinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            labels
        ).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        spinner.setSelection(selectedIndex.coerceIn(0, (labels.size - 1).coerceAtLeast(0)))
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parentView: AdapterView<*>?, view: View?, position: Int, id: Long) {
                onSelected(position)
            }
            override fun onNothingSelected(parentView: AdapterView<*>?) = Unit
        }
        parent.addView(spinner, LinearLayout.LayoutParams(-1, dp(50)).apply {
            bottomMargin = dp(5)
        })
        return spinner
    }

    private fun option(
        label: String,
        key: String,
        initial: Boolean,
        store: android.content.SharedPreferences = prefs
    ): Switch {
        return Switch(this).apply {
            text = label
            textSize = 14f
            setTextColor(textColor)
            isChecked = store.getBoolean(key, initial)
            setPadding(0, dp(7), 0, dp(7))
            setOnCheckedChangeListener { _, enabled ->
                store.edit().putBoolean(key, enabled).apply()
                when (key) {
                    "arrows_on", "pieces_on", "our_side_only" -> sendBroadcast(
                        Intent(FloatingMenuService.ACTION_OVERLAY_OPTIONS).setPackage(packageName)
                    )
                    "scan_on" -> sendBroadcast(
                        Intent(FloatingMenuService.ACTION_SCAN)
                            .setPackage(packageName)
                            .putExtra("enabled", enabled)
                    )
                }
            }
        }
    }

    private fun actionButton(label: String, selected: Boolean = false, onClick: () -> Unit) =
        TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = rounded(
                if (selected) selectedColor else 0xFF30394A.toInt(),
                14
            )
            setPadding(dp(12), dp(13), dp(12), dp(13))
            setOnClickListener { onClick() }
            val lp = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }
            layoutParams = lp
        }

    private fun sectionParams(top: Int = 14) = LinearLayout.LayoutParams(-1, -2).apply {
        topMargin = dp(top)
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun rounded(color: Int, stroke: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        setStroke(dp(1), stroke)
        cornerRadius = dp(radius).toFloat()
    }

    private fun requestCapture() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:$packageName")
                )
            )
            Toast.makeText(this, "อนุญาตเมนูลอยก่อนใช้โหมดสำรอง", Toast.LENGTH_LONG).show()
            return
        }
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
    }

    @Deprecated("Deprecated in Android API; required for the MediaProjection permission result on older project setup")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CAPTURE && resultCode == RESULT_OK && data != null) {
            val metrics = resources.displayMetrics
            startService(Intent(this, BoardOverlayService::class.java))
            startForegroundService(
                Intent(this, ScreenCaptureService::class.java)
                    .putExtra("resultCode", resultCode)
                    .putExtra("data", data)
                    .putExtra("width", metrics.widthPixels)
                    .putExtra("height", metrics.heightPixels)
            )
            Toast.makeText(this, "เริ่มอ่านผ่าน Screen Capture แล้ว", Toast.LENGTH_SHORT).show()
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val REQUEST_CAPTURE = 2001
    }
}
