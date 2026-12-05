package com.rin4803.boardassistant

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.content.Intent
import android.graphics.drawable.GradientDrawable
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
import com.rin4803.boardassistant.engine.GameRules
import com.rin4803.boardassistant.service.FloatingMenuService

class EngineSettingsActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("analysis_settings", MODE_PRIVATE) }
    private val floatingPrefs by lazy { getSharedPreferences("floating_menu", MODE_PRIVATE) }

    private val backgroundColor = 0xFF0F0B22.toInt()
    private val panelColor = 0xFF211A3D.toInt()
    private val selectedColor = 0xFF8E7AE6.toInt()
    private val textColor = 0xFFF7F4FF.toInt()
    private val mutedColor = 0xFFBDB4D8.toInt()

    private lateinit var chessRuleSection: LinearLayout
    private lateinit var checkersRuleSection: LinearLayout
    private lateinit var engineSection: LinearLayout
    private lateinit var availability: TextView
    private lateinit var chessDescription: TextView
    private lateinit var checkersDescription: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "ตั้งค่าเกมและกติกา"
        build()
    }

    private fun build() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20.dp(), 18.dp(), 20.dp(), 28.dp())
            setBackgroundColor(backgroundColor)
        }

        page.addView(TextView(this).apply {
            text = "ตั้งค่าเกม"
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(textColor)
        })
        page.addView(TextView(this).apply {
            text = "เลือกประเภทเกมและกติกาที่กำลังเล่น ระบบจะใช้ตัวเลือกนี้กำหนดขนาดกระดานและเส้นทางวิเคราะห์"
            textSize = 14f
            setTextColor(mutedColor)
            setPadding(0, 6.dp(), 0, 16.dp())
        })

        val gameOptions = listOf(
            "chess" to "หมากรุก",
            "checkers" to "หมากฮอส"
        )
        val savedMode = GameRules.mode(prefs)
        addSectionTitle(page, "ประเภทเกม")
        val gameModeSpinner = addSpinner(
            page,
            gameOptions.map { it.second },
            gameOptions.indexOfFirst { it.first == savedMode }.coerceAtLeast(0)
        ) { index ->
            val mode = gameOptions[index].first
            prefs.edit().putString(GameRules.KEY_GAME_MODE, mode).apply()
            refreshSections()
        }

        chessRuleSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        checkersRuleSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        addSectionTitle(chessRuleSection, "กติกาหมากรุก")
        addDescription(chessRuleSection, "เลือกชุดกติกาให้ตรงกับเกมที่เปิดอยู่")
        val savedChessVariant = GameRules.variantId(prefs, GameRules.MODE_CHESS)
        addSpinner(
            chessRuleSection,
            GameRules.chessVariants.map { it.title },
            GameRules.chessVariants.indexOfFirst { it.id == savedChessVariant }.coerceAtLeast(0)
        ) { index ->
            prefs.edit().putString(GameRules.KEY_CHESS_VARIANT, GameRules.chessVariants[index].id).apply()
            refreshSections()
        }
        chessDescription = addDescription(chessRuleSection, GameRules.chessVariants.first { it.id == savedChessVariant }.description)
        page.addView(chessRuleSection)

        addSectionTitle(checkersRuleSection, "กติกาหมากฮอส")
        addDescription(checkersRuleSection, "เลือกกติกาหมากฮอสไทย หมากฮอสอังกฤษ หรือหมากฮอสสากล")
        val savedCheckersVariant = GameRules.variantId(prefs, GameRules.MODE_CHECKERS)
        addSpinner(
            checkersRuleSection,
            GameRules.checkersVariants.map { it.title },
            GameRules.checkersVariants.indexOfFirst { it.id == savedCheckersVariant }.coerceAtLeast(0)
        ) { index ->
            prefs.edit().putString(GameRules.KEY_CHECKERS_VARIANT, GameRules.checkersVariants[index].id).apply()
            refreshSections()
        }
        checkersDescription = addDescription(checkersRuleSection, GameRules.checkersVariants.first { it.id == savedCheckersVariant }.description)
        page.addView(checkersRuleSection)

        availability = TextView(this).apply {
            textSize = 13f
            setTextColor(0xFFFFD891.toInt())
            setPadding(14.dp(), 12.dp(), 14.dp(), 12.dp())
            background = rounded(0xFF352B28.toInt(), 14)
        }
        page.addView(availability, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = 10.dp()
            bottomMargin = 12.dp()
        })

        engineSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(panelColor, 18)
            setPadding(14.dp(), 12.dp(), 14.dp(), 14.dp())
        }
        addSectionTitle(engineSection, "Engine และการวิเคราะห์")
        addDescription(engineSection, "Engine ที่ติดตั้งอยู่ในรุ่นนี้คือ Stockfish 19 แบบออฟไลน์")
        addSectionTitle(engineSection, "ความลึกการวิเคราะห์")
        val depthLabel = TextView(this).apply {
            textSize = 15f
            setTextColor(textColor)
        }
        val savedDepth = prefs.getInt("depth", 6).coerceIn(1, 18)
        depthLabel.text = "Depth: $savedDepth"
        engineSection.addView(depthLabel)
        engineSection.addView(SeekBar(this).apply {
            max = 17
            progress = savedDepth - 1
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = progress + 1
                    depthLabel.text = "Depth: $value"
                    if (fromUser) prefs.edit().putInt("depth", value).apply()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        })

        addSectionTitle(engineSection, "ฝั่งที่ฉันเล่น")
        val sideOptions = listOf(
            "auto" to "อัตโนมัติ",
            "white" to "ขาว",
            "black" to "ดำ"
        )
        val savedSide = prefs.getString("player_side", "auto")
        addSpinner(
            engineSection,
            sideOptions.map { it.second },
            sideOptions.indexOfFirst { it.first == savedSide }.coerceAtLeast(0)
        ) { index ->
            prefs.edit().putString("player_side", sideOptions[index].first).apply()
        }

        addSectionTitle(engineSection, "ตัวเลือก")
        engineSection.addView(option("แสดงคำแนะนำเฉพาะตาของเรา", "our_side_only", true))
        engineSection.addView(option("แสดงลูกศรบนกระดาน", "arrows_on", true, floatingPrefs))
        engineSection.addView(option("แสดง Top 3 moves", "top3", false))
        engineSection.addView(option("รอภาพนิ่งก่อนอ่านและวิเคราะห์", "stable_frame", true))
        page.addView(engineSection)

        addSectionTitle(page, "การแสดงผลและเมนูลอย")
        page.addView(option("เริ่มอ่านหน้าจออัตโนมัติ", "scan_on", true, floatingPrefs))
        addDescription(page, "ลากปุ่ม ♞ เพื่อย้ายตำแหน่ง แตะหนึ่งครั้งเพื่อเปิดหรือปิดแผงเมนู ลากแถบด้านบนของแผงเพื่อย้ายแผงแยกจากปุ่ม")

        val resetButton = TextView(this).apply {
            text = "คืนค่าตำแหน่งเมนูลอย"
            gravity = Gravity.CENTER
            textSize = 15f
            setTextColor(textColor)
            background = rounded(0xFF39315D.toInt(), 14)
            setPadding(12.dp(), 14.dp(), 12.dp(), 14.dp())
            setOnClickListener {
                sendBroadcast(Intent(FloatingMenuService.ACTION_RESET_POSITIONS).setPackage(packageName))
                android.widget.Toast.makeText(this@EngineSettingsActivity, "คืนค่าตำแหน่งปุ่มและแผงเมนูแล้ว", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        page.addView(resetButton, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = 12.dp()
        })

        val closeButton = TextView(this).apply {
            text = "เสร็จสิ้น"
            gravity = Gravity.CENTER
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = rounded(selectedColor, 16)
            setPadding(12.dp(), 15.dp(), 12.dp(), 15.dp())
            setOnClickListener { finish() }
        }
        page.addView(closeButton, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = 12.dp()
        })

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            addView(page)
        }
        setContentView(scroll)
        refreshSections()
    }

    private fun refreshSections() {
        if (!::availability.isInitialized) return
        val mode = GameRules.mode(prefs)
        chessRuleSection.visibility = if (mode == GameRules.MODE_CHESS) View.VISIBLE else View.GONE
        checkersRuleSection.visibility = if (mode == GameRules.MODE_CHECKERS) View.VISIBLE else View.GONE
        val supported = GameRules.supportsCurrentAnalysis(prefs)
        engineSection.visibility = if (supported) View.VISIBLE else View.GONE
        chessDescription.text = GameRules.selectedOption(prefs, GameRules.MODE_CHESS).description
        checkersDescription.text = GameRules.selectedOption(prefs, GameRules.MODE_CHECKERS).description
        availability.text = GameRules.analysisAvailability(prefs)
        availability.setTextColor(if (supported) 0xFF9EE7BC.toInt() else 0xFFFFD891.toInt())
        availability.background = rounded(if (supported) 0xFF1D392F.toInt() else 0xFF352B28.toInt(), 14)
    }

    private fun addSectionTitle(parent: LinearLayout, title: String) {
        parent.addView(TextView(this).apply {
            text = title
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(textColor)
            setPadding(0, 12.dp(), 0, 7.dp())
        })
    }

    private fun addDescription(parent: LinearLayout, message: String): TextView {
        val description = TextView(this).apply {
            text = message
            textSize = 13f
            setTextColor(mutedColor)
            setPadding(0, 3.dp(), 0, 8.dp())
        }
        parent.addView(description)
        return description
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
        parent.addView(spinner, LinearLayout.LayoutParams(-1, 52.dp()).apply {
            bottomMargin = 6.dp()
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
            setPadding(0, 8.dp(), 0, 8.dp())
            setOnCheckedChangeListener { _, value ->
                store.edit().putBoolean(key, value).apply()
                if (key == "arrows_on") {
                    sendBroadcast(android.content.Intent(FloatingMenuService.ACTION_OVERLAY_OPTIONS).setPackage(packageName))
                }
                if (key == "scan_on") {
                    sendBroadcast(android.content.Intent(FloatingMenuService.ACTION_SCAN).setPackage(packageName).putExtra("enabled", value))
                }
            }
        }
    }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius.dp().toFloat()
    }

    private fun Int.dp() = (this * resources.displayMetrics.density).toInt()

    override fun onResume() {
        super.onResume()
        if (::availability.isInitialized) refreshSections()
    }
}
