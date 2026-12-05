package com.rin4803.boardassistant

import android.app.*
import android.content.*
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.*
import com.rin4803.boardassistant.capture.ScreenCaptureService
import com.rin4803.boardassistant.service.ForegroundAppService
import com.rin4803.boardassistant.service.FloatingMenuService
import com.rin4803.boardassistant.service.BoardOverlayService
import com.rin4803.boardassistant.engine.EnginePack

class MainActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var board: TextView
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            when (i?.action) {
                ForegroundAppService.ACTION_FOREGROUND_APP -> status.text = "แอปที่อยู่ด้านหน้า: ${i.getStringExtra("label")}\nแพ็กเกจ: ${i.getStringExtra("package")}\nอ่านเนื้อหา: ${i.getStringExtra("contentSummary")?.take(180) ?: "ยังไม่มี"}"
                ScreenCaptureService.ACTION_BOARD -> board.text = "ผลอ่านกระดาน ${i.getIntExtra("size", 8)}×${i.getIntExtra("size", 8)} | ความมั่นใจ %.0f%% | ภาพนิ่ง ${i.getIntExtra("stableFrames", 0)} เฟรม\nหมาก: ${if (i.getBooleanExtra("piecesComplete", false)) "อ่านครบ %.0f%%".format(i.getFloatExtra("piecesConfidence", 0f) * 100) else "ยังอ่านไม่ครบ (${i.getIntExtra("unknownSquares", 64)} ช่อง)"}\n${i.getStringExtra("pieces") ?: ""}\n${i.getStringExtra("grid") ?: ""}".format(i.getFloatExtra("confidence", 0f)*100)
            }
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); buildUi(); registerReceiver(receiver, android.content.IntentFilter().apply { addAction(ForegroundAppService.ACTION_FOREGROUND_APP); addAction(ScreenCaptureService.ACTION_BOARD) }, RECEIVER_NOT_EXPORTED); Thread { val engine = EnginePack.installStockfish(this); runOnUiThread { status.text = if (engine != null) "Stockfish 19: พร้อมใช้งานออฟไลน์\nเลือกแอปเกมแล้วเริ่มอ่านกระดาน" else "Stockfish: ยังติดตั้งไม่สำเร็จ\nตรวจสอบพื้นที่ว่างในเครื่อง" } }.start() }
    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32,32,32,24); setBackgroundColor(0xFF0F172A.toInt()) }
        fun button(text: String, action: () -> Unit) = Button(this).apply { this.text = text; setOnClickListener { action() } }
        root.addView(TextView(this).apply { text = "BoardAssistant\nอ่านหน้าจอและกระดานแบบออฟไลน์"; textSize = 22f; setTextColor(0xFF10B981.toInt()); setPadding(0,0,0,20) })
        status = TextView(this).apply { text = "แอปที่อยู่ด้านหน้า: ยังไม่ได้เปิด Accessibility Service"; setTextColor(0xFFFFFFFF.toInt()); setPadding(0,8,0,16) }; root.addView(status)
        root.addView(button("เปิดสิทธิ์ตรวจจับแอปที่อยู่ด้านหน้า") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        root.addView(button("อนุญาตเมนูลอยเหนือแอปอื่น") { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:$packageName"))) })
        root.addView(button("เริ่มเมนูลอยและ Auto Detect") { if (Settings.canDrawOverlays(this)) { startForegroundService(Intent(this, FloatingMenuService::class.java)); startService(Intent(this, BoardOverlayService::class.java)) } else Toast.makeText(this, "กรุณาอนุญาตเมนูลอยก่อน", Toast.LENGTH_SHORT).show() })
        root.addView(button("ตั้งค่า engine และการวิเคราะห์") { startActivity(Intent(this, EngineSettingsActivity::class.java)) })
        root.addView(button("เริ่มอ่านอัตโนมัติ (ไม่แชร์หน้าจอ)") { startAccessibilityReading() })
        root.addView(button("ใช้แชร์หน้าจอเป็น fallback") { requestCapture() })
        root.addView(button("หยุดบริการและเมนูลอย") { stopService(Intent(this, ScreenCaptureService::class.java)); stopService(Intent(this, FloatingMenuService::class.java)); stopService(Intent(this, BoardOverlayService::class.java)) })
        root.addView(TextView(this).apply { text = "ผลวิเคราะห์กริด (ต้นแบบ):"; setTextColor(0xFFFFFFFF.toInt()); setPadding(0,20,0,8) })
        board = TextView(this).apply { text = "ยังไม่มีภาพหน้าจอ"; setTextColor(0xFFCBD5E1.toInt()); gravity = Gravity.TOP; setTextIsSelectable(true) }; root.addView(board, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
    }
    private fun requestCapture() { val m = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager; startActivityForResult(m.createScreenCaptureIntent(), REQUEST_CAPTURE) }
    private fun startAccessibilityReading() {
        if (!Settings.canDrawOverlays(this)) { Toast.makeText(this, "กรุณาอนุญาตเมนูลอยก่อน", Toast.LENGTH_SHORT).show(); return }
        startForegroundService(Intent(this, FloatingMenuService::class.java))
        startService(Intent(this, BoardOverlayService::class.java))
        Toast.makeText(this, "เริ่มอ่านผ่าน Accessibility แล้ว ไม่ต้องแชร์หน้าจอ", Toast.LENGTH_SHORT).show()
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) { super.onActivityResult(requestCode, resultCode, data); if (requestCode == REQUEST_CAPTURE && resultCode == RESULT_OK && data != null) { val dm = resources.displayMetrics; if (Settings.canDrawOverlays(this)) startService(Intent(this, BoardOverlayService::class.java)); startForegroundService(Intent(this, ScreenCaptureService::class.java).putExtra("resultCode", resultCode).putExtra("data", data).putExtra("width", dm.widthPixels).putExtra("height", dm.heightPixels)) } }
    override fun onDestroy() { unregisterReceiver(receiver); super.onDestroy() }
    companion object { const val REQUEST_CAPTURE = 1001 }
}
