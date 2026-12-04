package com.rin4803.boardassistant.service

import android.app.Service
import android.content.*
import android.graphics.*
import android.os.IBinder
import android.view.*
import kotlin.math.roundToInt

class BoardOverlayService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var view: BoardView
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            if (i?.action != ACTION_BOARD) return
            view.update(i.getFloatExtra("left", -1f), i.getFloatExtra("top", -1f), i.getFloatExtra("right", -1f), i.getFloatExtra("bottom", -1f), i.getIntExtra("size", 0), i.getFloatExtra("detectionConfidence", 0f), i.getIntExtra("stableFrames", 0), i.getBooleanExtra("piecesComplete", false), i.getFloatExtra("piecesConfidence", 0f), i.getIntExtra("unknownSquares", 64))
        }
    }
    override fun onCreate() {
        super.onCreate(); wm = getSystemService(WINDOW_SERVICE) as WindowManager; view = BoardView(this)
        val p = WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, -3)
        wm.addView(view, p); registerReceiver(receiver, IntentFilter(ACTION_BOARD), RECEIVER_NOT_EXPORTED)
    }
    override fun onDestroy() { unregisterReceiver(receiver); wm.removeView(view); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
    private class BoardView(c: Context) : View(c) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG); private var rect = RectF(); private var label = "กำลังค้นหากระดานอัตโนมัติ"
        fun update(l:Float,t:Float,r:Float,b:Float,size:Int,confidence:Float,stable:Int,complete:Boolean,pieceConfidence:Float,unknown:Int) {
            rect = if (l >= 0) RectF(l,t,r,b) else RectF()
            label = when {
                size <= 0 -> "ยังไม่พบกระดาน • กำลังค้นหาอัตโนมัติ"
                !complete -> "พบกระดาน ${size}×${size} • รออ่านหมาก (${unknown} ช่องไม่ชัด)"
                else -> "อ่านหมากแล้ว • %.0f%% • ภาพนิ่ง $stable เฟรม".format(pieceConfidence * 100)
            }
            invalidate()
        }
        override fun onDraw(canvas: Canvas) { super.onDraw(canvas); paint.style=Paint.Style.STROKE; paint.strokeWidth=3.dp(); paint.color=0xFF10B981.toInt(); if(!rect.isEmpty) { canvas.drawRect(rect,paint); for(i in 1 until 8){ val x=rect.left+rect.width()*i/8f; val y=rect.top+rect.height()*i/8f; canvas.drawLine(x,rect.top,x,rect.bottom,paint); canvas.drawLine(rect.left,y,rect.right,y,paint) } }; paint.style=Paint.Style.FILL; paint.textSize=14.dp(); paint.color=Color.WHITE; canvas.drawText(label, 18.dp(), 34.dp(), paint) }
        private fun Int.dp()=(this*resources.displayMetrics.density).roundToInt().toFloat()
    }
    companion object { const val ACTION_BOARD="com.rin4803.boardassistant.BOARD_RESULT" }
}
