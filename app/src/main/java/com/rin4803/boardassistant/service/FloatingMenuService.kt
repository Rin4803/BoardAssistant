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
        val autoDetect = GameRules.autoDetectEnabled(analysisPrefs)
        val gameLabel = TextView(this).apply {
            text = if (autoDetect) {
                "Auto detect • ค่าเริ่มต้น: ${GameRules.modeTitle(selectedMode)} / ${selectedRule.title}"
            } else {
                "${GameRules.modeTitle(selectedMode)} • ${selectedRule.title}"
            }
            textSize = 12f
            setTextColor(0xFFCFC7F0.toInt())
            setPadding(2.dp(), 2.dp(), 2.dp(), 8.dp())
            maxLines = 2
        }
        box.addView(gameLabel)

        val gameControls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        gameControls.addView(
            actionTile("เกม: ${GameRules.modeTitle(selectedMode)}", "สลับประเภทเกม") { cycleGameMode() },
            weightedParams()
        )
        gameControls.addView(
            actionTile("กติกา: ${quickRuleTitle()}", "เปลี่ยนกติกา") { cycleRule() },
            weightedParams()
        )
        gameControls.addView(
            actionTile("Auto: ${autoDetectTitle()}", "เปิดหรือปิดการตรวจจับเกมและกติกาอัตโนมัติ") { toggleAutoDetect() },
            weightedParams()
        )
        box.addView(gameControls)

        val analysisControls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        analysisControls.addView(
            actionTile("ฝั่ง: ${playerSideTitle()}", "เปลี่ยนฝั่งที่เล่น") { cyclePlayerSide() },
            weightedParams()
        )
        analysisControls.addView(
            actionTile("ตา: ${sideToMoveTitle()}", "เปลี่ยนตาที่ถึงคิวเดิน") { cycleSideToMove() },
            weightedParams()
        )
        analysisControls.addView(
            actionTile("Depth −", "ลดความลึกการวิเคราะห์") { adjustDepth(-1) },
            weightedParams()
        )
        analysisControls.addView(
            actionTile("Depth +", "เพิ่มความลึกการวิเคราะห์") { adjustDepth(1) },
            weightedParams()
        )
        box.addView(analysisControls)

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
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            android.graphics.PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = prefs.getInt("panel_x", 10.dp()).coerceIn(
                0, (displayWidth - panelWidth).coerceAtLeast(0)
            )
            y = prefs.getInt("panel_y", 150.dp()).coerceIn(
                0, (resources.displayMetrics.heightPixels - 420.dp()).coerceAtLeast(0)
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

    private fun toggleAutoDetect() {
        val next = !GameRules.autoDetectEnabled(analysisPrefs)
        analysisPrefs.edit().putBoolean(GameRules.KEY_AUTO_DETECT_GAME, next).apply()
        sendBroadcast(Intent(ACTION_OVERLAY_OPTIONS).setPackage(packageName))
    }

    private fun autoDetectTitle(): String =
        if (GameRules.autoDetectEnabled(analysisPrefs)) "เปิด" else "ปิด"

    private fun cycleGameMode() {
        val current = GameRules.mode(analysisPrefs)
        val next = if (current == GameRules.MODE_CHESS) GameRules.MODE_CHECKERS else GameRules.MODE_CHESS
        analysisPrefs.edit().putString(GameRules.KEY_GAME_MODE, next).apply()
        sendBroadcast(Intent(ACTION_OVERLAY_OPTIONS).setPackage(packageName))
    }

    private fun cycleRule() {
        val gameMode = GameRules.mode(analysisPrefs)
        val options = if (gameMode == GameRules.MODE_CHECKERS) GameRules.checkersVariants else GameRules.chessVariants
        val currentId = GameRules.variantId(analysisPrefs, gameMode)
        val currentIndex = options.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
        val next = options[(currentIndex + 1) % options.size]
        val key = if (gameMode == GameRules.MODE_CHECKERS) GameRules.KEY_CHECKERS_VARIANT else GameRules.KEY_CHESS_VARIANT
        analysisPrefs.edit().putString(key, next.id).apply()
        sendBroadcast(Intent(ACTION_OVERLAY_OPTIONS).setPackage(packageName))
    }

    private fun cyclePlayerSide() {
        val options = listOf("auto", "white", "black")
        val current = analysisPrefs.getString("player_side", "auto")
        val index = options.indexOf(current).coerceAtLeast(0)
        analysisPrefs.edit().putString("player_side", options[(index + 1) % options.size]).apply()
        sendBroadcast(Intent(ACTION_OVERLAY_OPTIONS).setPackage(packageName))
    }

    private fun cycleSideToMove() {
        val options = listOf("auto", "white", "black")
        val current = analysisPrefs.getString("side_to_move", "auto")
        val index = options.indexOf(current).coerceAtLeast(0)
        analysisPrefs.edit().putString("side_to_move", options[(index + 1) % options.size]).apply()
        sendBroadcast(Intent(ACTION_OVERLAY_OPTIONS).setPackage(packageName))
    }

    private fun sideToMoveTitle(): String = when (analysisPrefs.getString("side_to_move", "auto")) {
        "white" -> "ขาว/แดง"
        "black" -> "ดำ"
        else -> "อัตโนมัติ"
    }

    private fun adjustDepth(delta: Int) {
        val depth = (analysisPrefs.getInt("depth", 6) + delta).coerceIn(1, 18)
        analysisPrefs.edit().putInt("depth", depth).apply()
        sendBroadcast(Intent(ACTION_OVERLAY_OPTIONS).setPackage(packageName))
    }

    private fun quickRuleTitle(): String {
        val gameMode = GameRules.mode(analysisPrefs)
        val ruleId = GameRules.variantId(analysisPrefs, gameMode)
        return if (gameMode == GameRules.MODE_CHECKERS) {
            when (ruleId) {
                GameRules.CHECKERS_THAI -> "ไทย"
                GameRules.CHECKERS_ENGLISH -> "English"
                GameRules.CHECKERS_INTERNATIONAL -> "10×10"
                else -> "หมากฮอส"
            }
        } else {
            when (ruleId) {
                GameRules.CHESS_THAI -> "ไทย"
                GameRules.CHESS_960 -> "960"
                else -> "สากล"
            }
        }
    }

    private fun playerSideTitle(): String = when (analysisPrefs.getString("player_side", "auto")) {
        "white" -> "ขาว/แดง"
        "black" -> "ดำ"
        else -> "อัตโนมัติ"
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
        val depth = analysisPrefs.getInt("depth", 6)
        val auto = if (GameRules.autoDetectEnabled(analysisPrefs)) "เปิด" else "ปิด"
        return "$scanning\n${GameRules.modeTitle(gameMode)} • ${rule.title}\nAuto: $auto • ฝั่ง: ${playerSideTitle()} • ตา: ${sideToMoveTitle()} • Depth $depth"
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
