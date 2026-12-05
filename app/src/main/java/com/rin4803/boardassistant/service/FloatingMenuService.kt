package com.rin4803.boardassistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.os.Build
import android.view.*
import android.widget.*
import kotlin.math.abs
import kotlin.math.roundToInt

class FloatingMenuService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var bubble: TextView
    private var panel: LinearLayout? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var expanded = false
    private var scanOn = false
    private val prefs by lazy { getSharedPreferences("floating_menu", MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        startAssistantNotification()
        scanOn = prefs.getBoolean("scan_on", false)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        val bubbleX = prefs.getInt("bubble_x", 18.dp())
        val bubbleY = prefs.getInt("bubble_y", 180.dp())
        bubbleParams = WindowManager.LayoutParams(58.dp(), 58.dp(), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, -3).apply { gravity = Gravity.TOP or Gravity.END; x = bubbleX; y = bubbleY }
        bubble = TextView(this).apply { text = "♞"; textSize = 27f; gravity = Gravity.CENTER; setTextColor(Color.WHITE); background = bubbleBackground() }
        makeDraggable(bubble, bubbleParams!!, "bubble_x", "bubble_y") { togglePanel() }
        wm.addView(bubble, bubbleParams)
    }

    private fun startAssistantNotification() {
        val channelId = "assistant_status"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "BoardAssistant status", NotificationManager.IMPORTANCE_LOW).apply {
                description = "สถานะการอ่านกระดานและเมนูลอยแบบออฟไลน์"
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val launch = PendingIntent.getActivity(
            this, 10, Intent(this, com.rin4803.boardassistant.MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val depth = getSharedPreferences("analysis_settings", MODE_PRIVATE).getInt("depth", 6)
        val notification = Notification.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("BoardAssistant active")
            .setContentText("Depth: $depth | Following the board")
            .setSubText("กำลังแสดงทับแอปอื่นๆ")
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setContentIntent(launch)
            .build()
        startForeground(71, notification)
    }

    private fun togglePanel() {
        if (expanded) { try { panel?.let { wm.removeViewImmediate(it) } } catch (_: RuntimeException) {}; panel = null; panelParams = null; expanded = false; return }
        showPanel(); expanded = true
    }

    private fun showPanel() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18.dp(), 4.dp(), 18.dp(), 14.dp()); background = rounded(0xFF211A4B.toInt(), Color.TRANSPARENT, 24) }
        val handle = TextView(this).apply { text = "━━━━  ลากเพื่อย้ายเมนู  ━━━━"; textSize = 12f; gravity = Gravity.CENTER; setTextColor(0xFFB7A9F5.toInt()); setPadding(0, 0, 0, 4.dp()); isClickable = true }
        box.addView(handle, LinearLayout.LayoutParams(-1, 48.dp()))
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply { text = "BoardAssistant\nกำลังอ่านหน้าจอ"; textSize = 15f; setTextColor(Color.WHITE) }, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(actionButton("Ⅱ") { setScan(false) })
        header.addView(actionButton("×") { togglePanel() })
        box.addView(header)

        val row1 = LinearLayout(this)
        row1.addView(toggleTile("↗\nArrows", "arrows_on", true))
        row1.addView(toggleTile("♟\nMy moves", "our_side_only", true) { getSharedPreferences("analysis_settings", MODE_PRIVATE).edit().putBoolean("our_side_only", prefs.getBoolean("our_side_only", true)).apply() })
        row1.addView(toggleTile("⚖\nEval bar", "eval_on", false))
        row1.addView(toggleTile("♢\nThreats", "threats_on", false))
        row1.addView(toggleTile("♧\nTeacher", "teacher_on", false))
        box.addView(row1)
        val row2 = LinearLayout(this)
        row2.addView(toggleTile("◌\nHide", "hide_on", false) { togglePanel() })
        row2.addView(toggleTile("⚑\nReport", "report_on", false))
        row2.addView(toggleTile("▶\nScan", "scan_on", false) { setScan(!scanOn) })
        box.addView(row2)
        val status = TextView(this).apply { textSize = 12f; setTextColor(0xFFD8D0FF.toInt()); setPadding(0, 12.dp(), 0, 0); tag = "status"; text = statusText() }
        box.addView(status)

        val x = prefs.getInt("panel_x", 10.dp()); val y = prefs.getInt("panel_y", 150.dp())
        val panelWidth = minOf(350.dp(), (resources.displayMetrics.widthPixels - 16.dp()).coerceAtLeast(240.dp()))
        panelParams = WindowManager.LayoutParams(panelWidth, WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, -3).apply { gravity = Gravity.TOP or Gravity.END; this.x = x.coerceAtLeast(0); this.y = y.coerceAtLeast(0) }
        panel = box
        makeDraggable(handle, panelParams!!, "panel_x", "panel_y") { }
        wm.addView(box, panelParams)
    }

    private fun toggleTile(label: String, key: String, initial: Boolean, action: (() -> Unit)? = null): Button {
        val enabled = prefs.getBoolean(key, initial)
        val button = Button(this).apply { textSize = 11f; isAllCaps = false; setTextColor(Color.WHITE); setPadding(2.dp(), 0, 2.dp(), 0); layoutParams = LinearLayout.LayoutParams(0, 72.dp(), 1f).apply { setMargins(4.dp(), 6.dp(), 4.dp(), 0) } }
        fun render(on: Boolean) { button.text = label + if (on) "\nON" else "\nOFF"; button.background = rounded(if (on) 0xFF9B83F5.toInt() else 0xFF302668.toInt(), Color.TRANSPARENT, 16) }
        render(enabled)
        button.setOnClickListener {
            val next = !prefs.getBoolean(key, initial); prefs.edit().putBoolean(key, next).apply(); render(next); action?.invoke(); updateStatus()
        }
        return button
    }

    private fun updateStatus() { val tv = panel?.findViewWithTag<TextView>("status"); tv?.text = statusText() }
    private fun statusText() = "Auto Detect: ${if (scanOn) "กำลังค้นหากระดาน" else "หยุดอยู่"}\nแตะปุ่มเพื่อดู ON/OFF • ลากแถบด้านบนเพื่อย้ายเมนู\nอ่านอย่างเดียว • ไม่ควบคุมเกม"
    private fun setScan(value: Boolean) { scanOn = value; prefs.edit().putBoolean("scan_on", value).apply(); sendBroadcast(Intent(ACTION_SCAN).setPackage(packageName).putExtra("enabled", value)); updateStatus() }

    private fun actionButton(label: String, action: () -> Unit) = TextView(this).apply { text = label; textSize = 18f; gravity = Gravity.CENTER; setTextColor(Color.WHITE); setPadding(12.dp(), 0, 12.dp(), 0); setOnClickListener { action() } }

    private fun makeDraggable(view: View, params: WindowManager.LayoutParams, xKey: String, yKey: String, tap: () -> Unit) {
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> { downX = event.rawX; downY = event.rawY; startX = params.x; startY = params.y; true }
                MotionEvent.ACTION_MOVE -> {
                    val maxX = (resources.displayMetrics.widthPixels - 48.dp()).coerceAtLeast(0)
                    val maxY = (resources.displayMetrics.heightPixels - 72.dp()).coerceAtLeast(0)
                    params.x = (startX + downX - event.rawX).roundToInt().coerceIn(0, maxX)
                    params.y = (startY + event.rawY - downY).roundToInt().coerceIn(0, maxY)
                    try { wm.updateViewLayout(view, params) } catch (_: RuntimeException) { /* keep the service alive if Android detaches the overlay during a gesture */ }
                    true
                }
                MotionEvent.ACTION_UP -> { val moved = abs(event.rawX - downX) > 12 || abs(event.rawY - downY) > 12; try { prefs.edit().putInt(xKey, params.x).putInt(yKey, params.y).apply() } catch (_: RuntimeException) {}; if (!moved) tap(); true }
                else -> true
            }
        }
    }
    private fun bubbleBackground() = rounded(0xFF251B5A.toInt(), 0xFFA78BFA.toInt(), 30)
    private fun rounded(color: Int, stroke: Int, radius: Int) = GradientDrawable().apply { setColor(color); if (stroke != Color.TRANSPARENT) setStroke(1.dp(), stroke); cornerRadius = radius.dp().toFloat() }
    private fun Int.dp() = (this * resources.displayMetrics.density).roundToInt()
    override fun onDestroy() { try { panel?.let { wm.removeViewImmediate(it) } } catch (_: RuntimeException) {}; try { if (::bubble.isInitialized) wm.removeViewImmediate(bubble) } catch (_: RuntimeException) {}; super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
    companion object { const val ACTION_SCAN = "com.rin4803.boardassistant.SCAN" }
}
