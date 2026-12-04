package com.rin4803.boardassistant.service

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.view.*
import android.widget.*
import kotlin.math.roundToInt

class FloatingMenuService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var bubble: TextView
    private var panel: LinearLayout? = null
    private var expanded = false
    private var downX = 0f; private var downY = 0f; private var startX = 0; private var startY = 0
    private lateinit var bubbleParams: WindowManager.LayoutParams

    override fun onCreate() {
        super.onCreate(); wm = getSystemService(WINDOW_SERVICE) as WindowManager
        bubbleParams = WindowManager.LayoutParams(58.dp(), 58.dp(), WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, -3).apply { gravity = Gravity.TOP or Gravity.END; x = 18.dp(); y = 180.dp() }
        bubble = TextView(this).apply { text = "♞"; textSize = 27f; gravity = Gravity.CENTER; setTextColor(Color.WHITE); background = bg(0xFF251B5A.toInt(), 0xFFA78BFA.toInt(), 30) }
        bubble.setOnTouchListener { _, e ->
            when (e.action) { MotionEvent.ACTION_DOWN -> { downX=e.rawX; downY=e.rawY; startX=bubbleParams.x; startY=bubbleParams.y; true }
                MotionEvent.ACTION_UP -> { if (kotlin.math.abs(e.rawX-downX)<12 && kotlin.math.abs(e.rawY-downY)<12) toggle(); true }
                MotionEvent.ACTION_MOVE -> { bubbleParams.x = (startX + downX - e.rawX).roundToInt(); bubbleParams.y = (startY + e.rawY - downY).roundToInt(); wm.updateViewLayout(bubble,bubbleParams); true }
                else -> true }
        }
        wm.addView(bubble, bubbleParams)
    }
    private fun toggle() { if (expanded) { panel?.let { wm.removeView(it) }; panel=null; expanded=false } else { showPanel(); expanded=true } }
    private fun showPanel() {
        val box = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(18.dp(),16.dp(),18.dp(),14.dp()); background=bg(0xFF211A4B.toInt(), Color.TRANSPARENT, 24) }
        val header = LinearLayout(this).apply { gravity=Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply { text="BoardAssistant\nกำลังสแกน"; textSize=16f; setTextColor(Color.WHITE) }, LinearLayout.LayoutParams(0,-2,1f))
        header.addView(button("Ⅱ") { sendScan(false) }); header.addView(button("×") { toggle() }); box.addView(header)
        val row1=LinearLayout(this); row1.addView(tile("↗\nArrows")); row1.addView(tile("⚖\nEval bar")); row1.addView(tile("♢\nThreats")); row1.addView(tile("♧\nTeacher")); box.addView(row1)
        val row2=LinearLayout(this); row2.addView(tile("◌\nHide") { toggle() }); row2.addView(tile("⚑\nReport")); row2.addView(tile("▶\nScan") { sendScan(true) }); box.addView(row2)
        val info=TextView(this).apply { text="\nAuto Detect: กำลังค้นหาตาราง 8×8/10×10\nอ่านอย่างเดียว • ไม่ควบคุมเกม"; textSize=12f; setTextColor(0xFFD8D0FF.toInt()) }; box.addView(info)
        val p=WindowManager.LayoutParams(330.dp(), WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, -3).apply { gravity=Gravity.TOP or Gravity.END; x=10.dp(); y=150.dp() }
        panel=box; wm.addView(box,p)
    }
    private fun tile(label:String, action:()->Unit = {}) = Button(this).apply { text=label; textSize=11f; isAllCaps=false; setTextColor(Color.WHITE); background=bg(0xFF302668.toInt(),Color.TRANSPARENT,16); setOnClickListener{action()}; layoutParams=LinearLayout.LayoutParams(0,70.dp(),1f).apply { setMargins(4.dp(),6.dp(),4.dp(),0) } }
    private fun button(t:String, action:()->Unit) = TextView(this).apply { text=t; textSize=18f; gravity=Gravity.CENTER; setTextColor(Color.WHITE); setPadding(12.dp(),0,12.dp(),0); setOnClickListener{action()} }
    private fun bg(color:Int, stroke:Int, radius:Int)=GradientDrawable().apply { setColor(color); if(stroke!=Color.TRANSPARENT)setStroke(1.dp(),stroke); cornerRadius=radius.dp().toFloat() }
    private fun sendScan(on:Boolean)=sendBroadcast(Intent(ACTION_SCAN).setPackage(packageName).putExtra("enabled",on))
    private fun Int.dp()=(this*resources.displayMetrics.density).roundToInt()
    override fun onDestroy(){ panel?.let{wm.removeView(it)}; if(::bubble.isInitialized)wm.removeView(bubble); super.onDestroy() }
    override fun onBind(intent:Intent?):IBinder?=null
    companion object { const val ACTION_SCAN="com.rin4803.boardassistant.SCAN" }
}
