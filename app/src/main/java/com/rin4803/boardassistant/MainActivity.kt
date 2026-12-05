package com.rin4803.boardassistant

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.rin4803.boardassistant.capture.ScreenCaptureService
import com.rin4803.boardassistant.engine.EnginePack
import com.rin4803.boardassistant.engine.GameRules
import com.rin4803.boardassistant.service.BoardOverlayService
import com.rin4803.boardassistant.service.FloatingMenuService
import com.rin4803.boardassistant.service.ForegroundAppService

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var board: TextView
    private var receiverRegistered = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ForegroundAppService.ACTION_FOREGROUND_APP -> {
                    status.text = "แอปที่อยู่ด้านหน้า: ${intent.getStringExtra("label")}\n" +
                        "แพ็กเกจ: ${intent.getStringExtra("package")}\n" +
                        "ข้อความที่อ่านได้: ${intent.getStringExtra("contentSummary")?.take(180) ?: "ยังไม่มี"}"
                }
                ScreenCaptureService.ACTION_BOARD -> {
                    val gameMode = intent.getStringExtra("gameMode").orEmpty()
                    val gameTitle = if (gameMode == GameRules.MODE_CHECKERS) "หมากฮอส" else "หมากรุก"
                    val ruleLabel = intent.getStringExtra("ruleLabel").orEmpty()
                    val complete = intent.getBooleanExtra("piecesComplete", false)
                    val size = intent.getIntExtra("size", 0)
                    val unknown = intent.getIntExtra("unknownSquares", 0)
                    val confidence = intent.getFloatExtra("piecesConfidence", 0f)
                    board.text = buildString {
                        append("$gameTitle • $ruleLabel\n")
                        append("กระดาน: ${size}×$size | ภาพนิ่ง ${intent.getIntExtra("stableFrames", 0)} เฟรม\n")
                        append(intent.getStringExtra("analysisStatus").orEmpty()).append('\n')
                        if (complete) {
                            append("อ่านหมากครบ • ความมั่นใจ ${"%.0f".format(confidence * 100f)}%\n")
                        } else {
                            append("ช่องที่ยังอ่านไม่ได้: $unknown\n")
                        }
                        append("FEN: ${intent.getStringExtra("fen").orEmpty()}\n")
                        append("ตำแหน่งหมาก: ${intent.getStringExtra("pieces").orEmpty()}\n")
                        append("กริด: ${intent.getStringExtra("grid").orEmpty()}")
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        registerAppReceiver()

        Thread {
            val engine = EnginePack.installStockfish(this)
            runOnUiThread {
                status.text = if (engine != null) {
                    "Stockfish 19: พร้อมใช้งานออฟไลน์\nเลือกหมากรุกสากลในหน้าตั้งค่าเพื่อเปิดการวิเคราะห์"
                } else {
                    "Stockfish: ติดตั้งไม่สำเร็จ\nตรวจสอบพื้นที่ว่างในเครื่อง"
                }
            }
        }.start()
    }

    private fun registerAppReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(ForegroundAppService.ACTION_FOREGROUND_APP)
            addAction(ScreenCaptureService.ACTION_BOARD)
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
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 22)
            setBackgroundColor(0xFF0F172A.toInt())
        }

        fun button(label: String, action: () -> Unit) = Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { action() }
        }

        root.addView(TextView(this).apply {
            text = "BoardAssistant\nอ่านกระดานและวิเคราะห์แบบออฟไลน์"
            textSize = 22f
            setTextColor(0xFF10B981.toInt())
            setPadding(0, 0, 0, 18)
        })

        status = TextView(this).apply {
            text = "กำลังตรวจสอบ Stockfish และสถานะบริการ..."
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, 8, 0, 12)
        }
        root.addView(status)

        root.addView(button("เปิดสิทธิ์ตรวจจับแอปที่อยู่ด้านหน้า") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(button("อนุญาตเมนูลอยเหนือแอปอื่น") {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:$packageName")
                )
            )
        })
        root.addView(button("ตั้งค่าเกม กติกา และการวิเคราะห์") {
            startActivity(Intent(this, EngineSettingsActivity::class.java))
        })
        root.addView(button("เริ่มอ่านอัตโนมัติและแสดงเมนูลอย") {
            startAccessibilityReading()
        })
        root.addView(button("เริ่มอ่านด้วย Screen Capture (สำรอง)") {
            requestCapture()
        })
        root.addView(button("หยุดบริการและเมนูลอย") {
            stopService(Intent(this, ScreenCaptureService::class.java))
            stopService(Intent(this, FloatingMenuService::class.java))
            stopService(Intent(this, BoardOverlayService::class.java))
        })

        root.addView(TextView(this).apply {
            text = "ผลตรวจจับกระดาน"
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, 16, 0, 8)
        })
        board = TextView(this).apply {
            text = "ยังไม่มีภาพหน้าจอ\nเปิด Accessibility Service แล้วเริ่มอ่านหน้าจอ"
            setTextColor(0xFFCBD5E1.toInt())
            gravity = Gravity.TOP
            setTextIsSelectable(true)
            textSize = 12f
        }
        root.addView(board, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }

    private fun requestCapture() {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
    }

    private fun startAccessibilityReading() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "กรุณาอนุญาตเมนูลอยก่อน", Toast.LENGTH_SHORT).show()
            return
        }
        startForegroundService(Intent(this, FloatingMenuService::class.java))
        startService(Intent(this, BoardOverlayService::class.java))
        Toast.makeText(
            this,
            "เริ่มบริการเมนูลอยแล้ว • ตรวจสอบว่าเปิด Accessibility Service อยู่",
            Toast.LENGTH_LONG
        ).show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CAPTURE && resultCode == RESULT_OK && data != null) {
            val metrics = resources.displayMetrics
            if (Settings.canDrawOverlays(this)) {
                startService(Intent(this, BoardOverlayService::class.java))
            }
            startForegroundService(
                Intent(this, ScreenCaptureService::class.java)
                    .putExtra("resultCode", resultCode)
                    .putExtra("data", data)
                    .putExtra("width", metrics.widthPixels)
                    .putExtra("height", metrics.heightPixels)
            )
        }
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            try { unregisterReceiver(receiver) } catch (_: IllegalArgumentException) {}
            receiverRegistered = false
        }
        super.onDestroy()
    }

    companion object {
        const val REQUEST_CAPTURE = 1001
    }
}
