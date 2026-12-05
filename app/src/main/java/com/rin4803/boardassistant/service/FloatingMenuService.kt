package com.rin4803.boardassistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ArrayAdapter
import android.widget.AdapterView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.rin4803.boardassistant.EngineSettingsActivity
import com.rin4803.boardassistant.MainActivity
import com.rin4803.boardassistant.engine.GameRules
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Draggable launcher bubble and draggable control panel.
 * A short tap opens/closes the panel; moving either handle only repositions it.
 */
class FloatingMenuService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var bubble: TextView
    private var panel: LinearLayout? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var expanded = false
    private var scanOn = true
    private var statusView: TextView? = null
    private val prefs by lazy { getSharedPreferences("floating_menu", MODE_PRIVATE) }
    private val analysisPrefs by lazy { getSharedPreferences("analysis_settings", MODE_PRIVATE) }
    private var controlReceiverRegistered = false
    private val controlReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_RESET_POSITIONS -> resetPositions()
                ACTION_SCAN -> {
                    scanOn = intent.getBooleanExtra("enabled", prefs.getBoolean("scan_on", true))
                    refreshOpenPanel()
                }
                ACTION_OVERLAY_OPTIONS -> refreshOpenPanel()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        startAssistantNotification()
        registerControlReceiver()
        scanOn = prefs.getBoolean("scan_on", true)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager

        bubbleParams = WindowManager.LayoutParams(
            58.dp(), 58.dp(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = prefs.getInt("bubble_x", 18.dp()).coerceIn(
                0, (resources.displayMetrics.widthPixels - 58.dp()).coerceAtLeast(0)
            )
            y = prefs.getInt("bubble_y", 180.dp()).coerceIn(
                0, (resources.displayMetrics.heightPixels - 58.dp()).coerceAtLeast(0)
            )
        }

        bubble = TextView(this).apply {
            text = "♞"
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = bubbleBackground()
            contentDescription = "เปิดหรือปิดเมนู BoardAssistant; ลากเพื่อย้ายตำแหน่ง"
            elevation = 10.dp().toFloat()
        }
        attachDragAndTap(bubble, bubbleParams!!, "bubble_x", "bubble_y") { togglePanel() }
        wm.addView(bubble, bubbleParams)
        prefs.edit().putBoolean("assistant_active", true).apply()
    }

    private fun registerControlReceiver() {
        if (controlReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(ACTION_RESET_POSITIONS)
            addAction(ACTION_SCAN)
            addAction(ACTION_OVERLAY_OPTIONS)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(controlReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(controlReceiver, filter)
        }
        controlReceiverRegistered = true
    }

    private fun startAssistantNotification() {
        val channelId = "assistant_status"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "BoardAssistant status",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "สถานะการอ่านกระดานและเมนูลอยแบบออฟไลน์"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }

        val launch = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val depth = analysisPrefs.getInt("depth", 6)
        val notification = Notification.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("BoardAssistant active")
            .setContentText("Depth: $depth | Board tracking")
            .setSubText("แตะเพื่อเปิดแอป • เมนูลอยลากย้ายได้")
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(launch)
            .build()
        startForeground(71, notification)
    }

    private fun refreshOpenPanel() {
        if (!expanded) return
        removePanel()
        showPanel()
    }

    private fun togglePanel() {
        if (expanded) {
            removePanel()
        } else {
            showPanel()
        }
    }

    private fun removePanel() {
        try {
            panel?.let { wm.removeViewImmediate(it) }
        } catch (_: RuntimeException) {
            // The system may already have detached an overlay during permission changes.
        }
        panel = null
        panelParams = null
        statusView = null
        expanded = false
    }

    private fun showPanel() {
        if (expanded) return

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(14.dp(), 10.dp(), 14.dp(), 14.dp())
            background = rounded(0xF21B1737.toInt(), 0xFF7664C8.toInt(), 22)
            elevation = 14.dp().toFloat()
        }

        // The handle is a dedicated drag target so the action buttons remain easy to tap.
        val handle = TextView(this).apply {
            text = "⠿   ลากแถบนี้เพื่อย้ายแผง"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(0xFFD5CCFF.toInt())
            setPadding(0, 2.dp(), 0, 8.dp())
            contentDescription = "ลากเพื่อย้ายแผงเมนู"
        }
        box.addView(handle, LinearLayout.LayoutParams(-1, 34.dp()))

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(
            TextView(this).apply {
                text = "BoardAssistant"
                textSize = 17f
                setTextColor(Color.WHITE)
            },
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        header.addView(actionButton("⚙") { openSettings() }.apply { contentDescription = "ตั้งค่า" })
        header.addView(actionButton("×") { removePanel() }.apply { contentDescription = "ปิดแผงเมนู" })
        box.addView(header)

        val selectedMode = GameRules.mode(analysisPrefs)
        val selectedRule = GameRules.selectedOption(analysisPrefs)
        val gameLabel = TextView(this).apply {
            text = "${GameRules.modeTitle(selectedMode)} • ${selectedRule.title}"
            textSize = 12f
            setTextColor(0xFFCFC7F0.toInt())
            setPadding(2.dp(), 2.dp(), 2.dp(), 8.dp())
            maxLines = 2
        }
        box.addView(gameLabel)

        fun addQuickSpinner(title: String, labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
            box.addView(TextView(this).apply {
                text = title
                textSize = 12f
                setTextColor(0xFFD5CCFF.toInt())
                setPadding(2.dp(), 7.dp(), 2.dp(), 2.dp())
            })
            val spinner = Spinner(this)
            spinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, labels).also {
                it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
            }
            spinner.setSelection(selected.coerceIn(0, (labels.size - 1).coerceAtLeast(0)))
            spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) { onSelect(position) }
                override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            }
            box.addView(spinner, LinearLayout.LayoutParams(-1, 44.dp()))
        }

        val modes = listOf(GameRules.MODE_CHESS to "หมากรุก", GameRules.MODE_CHECKERS to "หมากฮอส")
        addQuickSpinner("ประเภทเกม", modes.map { it.second }, modes.indexOfFirst { it.first == selectedMode }.coerceAtLeast(0)) { index ->
            analysisPrefs.edit().putString(GameRules.KEY_GAME_MODE, modes[index].first).apply()
            sendBroadcast(Intent(ACTION_OVERLAY_OPTIONS).setPackage(packageName))
            refreshOpenPanel()
        }
        val rules = if (selectedMode == GameRules.MODE_CHECKERS) GameRules.checkersVariants else GameRules.chessVariants
        addQuickSpinner("กติกา", rules.map { it.title }, rules.indexOfFirst { it.id == selectedRule.id }.coerceAtLeast(0)) { index ->
            val key = if (selectedMode == GameRules.MODE_CHECKERS) GameRules.KEY_CHECKERS_VARIANT else GameRules.KEY_CHESS_VARIANT
            analysisPrefs.edit().putString(key, rules[index].id).apply()
            sendBroadcast(Intent(ACTION_OVERLAY_OPTIONS).setPackage(packageName))
            refreshOpenPanel()
        }
        val sideOptions = listOf("auto" to "อัตโนมัติ", "white" to "ฝ่ายขาว", "black" to "ฝ่ายดำ")
        addQuickSpinner("ฝ่ายที่เล่น", sideOptions.map { it.second }, sideOptions.indexOfFirst { it.first == analysisPrefs.getString("player_side", "auto") }.coerceAtLeast(0)) { index ->
            analysisPrefs.edit().putString("player_side", sideOptions[index].first).apply()
            sendBroadcast(Intent(ACTION_OVERLAY_OPTIONS).setPackage(packageName))
        }
        addQuickSpinner("ตาที่ถึงคิวเดิน", sideOptions.map { it.second }, sideOptions.indexOfFirst { it.first == analysisPrefs.getString("side_to_move", "auto") }.coerceAtLeast(0)) { index ->
            analysisPrefs.edit().putString("side_to_move", sideOptions[index].first).apply()
            sendBroadcast(Intent(ACTION_OVERLAY_OPTIONS).setPackage(packageName))
        }
        val savedDepth = analysisPrefs.getInt("depth", 6).coerceIn(1, 18)
        val depthLabel = TextView(this).apply {
            text = "ความลึกการวิเคราะห์: ระดับ $savedDepth"
            textSize = 12f
            setTextColor(0xFFD5CCFF.toInt())
            setPadding(2.dp(), 8.dp(), 2.dp(), 2.dp())
        }
        box.addView(depthLabel)
        box.addView(SeekBar(this).apply {
            max = 17
            progress = savedDepth - 1
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    depthLabel.text = "ความลึกการวิเคราะห์: ระดับ ${progress + 1}"
                    if (fromUser) analysisPrefs.edit().putInt("depth", progress + 1).apply()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    sendBroadcast(Intent(ACTION_OVERLAY_OPTIONS).setPackage(packageName))
                }
            })
        }, LinearLayout.LayoutParams(-1, 38.dp()))

        val scanControl = toggleTile(
            "อ่านกระดาน",
            "scan_on",
            true,
            prefs,
            ACTION_SCAN
        ) {
            scanOn = prefs.getBoolean("scan_on", true)
        }.apply {
            textSize = 14f
            minHeight = 56.dp()
            minimumHeight = 56.dp()
        }
        box.addView(scanControl, LinearLayout.LayoutParams(-1, 58.dp()).apply {
            topMargin = 8.dp()
        })

        statusView = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFFE1DCF8.toInt())
            setPadding(2.dp(), 12.dp(), 2.dp(), 0)
            text = statusText()
        }
        box.addView(statusView)

        val displayWidth = resources.displayMetrics.widthPixels
        val panelWidth = minOf(360.dp(), (displayWidth - 16.dp()).coerceAtLeast(230.dp()))
        panelParams = WindowManager.LayoutParams(
            panelWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = prefs.getInt("panel_x", 10.dp()).coerceIn(
                0, (displayWidth - panelWidth).coerceAtLeast(0)
            )
            y = prefs.getInt("panel_y", 150.dp()).coerceIn(
                0, (resources.displayMetrics.heightPixels - 300.dp()).coerceAtLeast(0)
            )
        }

        panel = box
        attachDragAndTap(handle, panelParams!!, "panel_x", "panel_y") { /* handle is for dragging only */ }
        wm.addView(box, panelParams)
        expanded = true
    }

    private fun toggleTile(
        label: String,
        key: String,
        initial: Boolean,
        store: android.content.SharedPreferences,
        actionName: String,
        onChanged: (() -> Unit)? = null
    ): Button {
        val button = Button(this).apply {
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            minHeight = 48.dp()
            minimumHeight = 48.dp()
            setPadding(4.dp(), 0, 4.dp(), 0)
            background = rounded(0xFF30285C.toInt(), Color.TRANSPARENT, 14)
        }

        fun render(enabled: Boolean) {
            button.text = if (key == "scan_on") {
                if (enabled) "หยุดอ่านกระดาน" else "เริ่มอ่านกระดาน"
            } else {
                "$label\\n${if (enabled) "เปิด" else "ปิด"}"
            }
            button.background = rounded(
                if (enabled) 0xFF765FD0.toInt() else 0xFF30285C.toInt(),
                Color.TRANSPARENT,
                14
            )
        }

        render(store.getBoolean(key, initial))
        button.setOnClickListener {
            val next = !store.getBoolean(key, initial)
            store.edit().putBoolean(key, next).apply()
            render(next)
            if (key == "scan_on") scanOn = next
            onChanged?.invoke()
            sendBroadcast(Intent(actionName).setPackage(packageName).putExtra("enabled", next))
            updateStatus()
        }
        return button
    }

    private fun actionTile(label: String, description: String, action: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            isAllCaps = false
            setTextColor(Color.WHITE)
            minHeight = 48.dp()
            minimumHeight = 48.dp()
            setPadding(4.dp(), 0, 4.dp(), 0)
            background = rounded(0xFF39315F.toInt(), Color.TRANSPARENT, 14)
            contentDescription = description
            setOnClickListener { action() }
        }
    }

    private fun actionButton(label: String, action: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 19f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setPadding(12.dp(), 6.dp(), 12.dp(), 6.dp())
        setOnClickListener { action() }
    }

    /**
     * A tap triggers the action. A drag updates and persists the overlay position.
     * The same handler is used for the launcher bubble and the panel's drag handle.
     */
    private fun attachDragAndTap(
        view: View,
        params: WindowManager.LayoutParams,
        xKey: String,
        yKey: String,
        tap: () -> Unit
    ) {
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        val touchSlop = 10.dp().toFloat()

        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) dragging = true

                    if (dragging) {
                        val metrics = resources.displayMetrics
                        val actualWidth = view.width.takeIf { it > 0 } ?: params.width.takeIf { it > 0 } ?: 58.dp()
                        val actualHeight = view.height.takeIf { it > 0 } ?: params.height.takeIf { it > 0 } ?: 58.dp()
                        val maxX = (metrics.widthPixels - actualWidth).coerceAtLeast(0)
                        val maxY = (metrics.heightPixels - actualHeight).coerceAtLeast(0)

                        // Layout gravity is TOP|END: increasing x moves the view left.
                        params.x = (startX - dx).roundToInt().coerceIn(0, maxX)
                        params.y = (startY + dy).roundToInt().coerceIn(0, maxY)
                        try {
                            wm.updateViewLayout(view, params)
                        } catch (_: RuntimeException) {
                            // Ignore transient detach errors; the saved coordinates remain valid.
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    savePosition(params, xKey, yKey)
                    if (!dragging) tap()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    savePosition(params, xKey, yKey)
                    true
                }
                else -> true
            }
        }
    }

    private fun savePosition(params: WindowManager.LayoutParams, xKey: String, yKey: String) {
        prefs.edit().putInt(xKey, params.x).putInt(yKey, params.y).apply()
    }

    private fun openSettings() {
        try {
            startActivity(Intent(this, EngineSettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            Toast.makeText(this, "เปิดหน้าตั้งค่าไม่สำเร็จ", Toast.LENGTH_SHORT).show()
        }
    }

    private fun resetPositions() {
        prefs.edit().remove("bubble_x").remove("bubble_y").remove("panel_x").remove("panel_y").apply()
        bubbleParams?.let {
            it.x = 18.dp()
            it.y = 180.dp()
            try { wm.updateViewLayout(bubble, it) } catch (_: RuntimeException) {}
        }
        panelParams?.let {
            it.x = 10.dp()
            it.y = 150.dp()
            try { panel?.let { view -> wm.updateViewLayout(view, it) } } catch (_: RuntimeException) {}
        }
    }

    private fun statusText(): String {
        val gameMode = GameRules.mode(analysisPrefs)
        val rule = GameRules.selectedOption(analysisPrefs)
        val scanning = if (scanOn) "กำลังอ่านหน้าจอ" else "หยุดอ่านหน้าจอ"
        return "$scanning\n${GameRules.modeTitle(gameMode)} • ${rule.title}"
    }

    private fun updateStatus() {
        statusView?.text = statusText()
    }

    private fun weightedParams() = LinearLayout.LayoutParams(0, 54.dp(), 1f).apply {
        setMargins(3.dp(), 5.dp(), 3.dp(), 0)
    }

    private fun bubbleBackground() = rounded(0xFF251B5A.toInt(), 0xFFA78BFA.toInt(), 30)
    private fun rounded(color: Int, stroke: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        if (stroke != Color.TRANSPARENT) setStroke(1.dp(), stroke)
        cornerRadius = radius.dp().toFloat()
    }
    private fun Int.dp() = (this * resources.displayMetrics.density).roundToInt()

    override fun onDestroy() {
        if (controlReceiverRegistered) {
            try { unregisterReceiver(controlReceiver) } catch (_: IllegalArgumentException) {}
            controlReceiverRegistered = false
        }
        removePanel()
        try {
            if (::bubble.isInitialized) wm.removeViewImmediate(bubble)
        } catch (_: RuntimeException) {
            // The overlay may already have been detached by Android.
        }
        prefs.edit().putBoolean("assistant_active", false).apply()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_SCAN = "com.rin4803.boardassistant.SCAN"
        const val ACTION_OVERLAY_OPTIONS = "com.rin4803.boardassistant.OVERLAY_OPTIONS"
        const val ACTION_RESET_POSITIONS = "com.rin4803.boardassistant.RESET_POSITIONS"
    }
}
