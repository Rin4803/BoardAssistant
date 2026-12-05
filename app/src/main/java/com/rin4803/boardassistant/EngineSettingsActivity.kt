package com.rin4803.boardassistant

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.*

class EngineSettingsActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("analysis_settings", MODE_PRIVATE) }
    private val purple = 0xFF211A4B.toInt(); private val selected = 0xFF9B83F5.toInt(); private val textColor = 0xFFF7F5FF.toInt(); private val muted = 0xFFBDB4E1.toInt()
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); build() }
    private fun build() {
        val root = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; setPadding(28,28,28,24); setBackgroundColor(0xFF0F0B2B.toInt()) }
        root.addView(TextView(this).apply { text="ตั้งค่า engine และการวิเคราะห์\nAnalysis settings"; textSize=25f; setTextColor(textColor); setPadding(0,0,0,18) })
        root.addView(TextView(this).apply { text="เลือก engine ที่ใช้คำนวณคำแนะนำบนเครื่อง"; textSize=15f; setTextColor(muted); setPadding(0,0,0,12) })
        val engines = listOf("Stockfish 19" to "แรงสุด • UCI", "Maia" to "สไตล์คล้ายมนุษย์", "Rodent IV" to "ทดลอง", "Patricia 5.1" to "ค่าเริ่มต้น")
        val group = RadioGroup(this).apply { orientation=RadioGroup.VERTICAL }
        engines.forEach { (name, desc) ->
            val row=RadioButton(this).apply { text="$name\n$desc"; textSize=16f; setTextColor(textColor); buttonTintList=android.content.res.ColorStateList.valueOf(selected); setPadding(18,10,12,10); background=rounded(purple,20); tag=name }
            group.addView(row, RadioGroup.LayoutParams(-1,72).apply { setMargins(0,4,0,4) })
        }
        val saved = prefs.getString("engine", "Patricia 5.1"); for(i in 0 until group.childCount) if(group.getChildAt(i).tag==saved) (group.getChildAt(i) as RadioButton).isChecked=true
        group.setOnCheckedChangeListener { _, id -> prefs.edit().putString("engine", (group.findViewById<RadioButton>(id).tag as String)).apply() }; root.addView(group)
        root.addView(section("ระดับการวิเคราะห์"))
        val depthLabel=TextView(this).apply { setTextColor(textColor); textSize=17f }; val depth=prefs.getInt("depth",6); depthLabel.text="Depth / Level: $depth"
        root.addView(depthLabel); root.addView(SeekBar(this).apply { max=17; progress=depth.coerceIn(1,18)-1; setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener{override fun onProgressChanged(s:SeekBar?,p:Int,f:Boolean){val v=p+1;depthLabel.text="Depth / Level: $v";prefs.edit().putInt("depth",v).apply()};override fun onStartTrackingTouch(s:SeekBar?){};override fun onStopTrackingTouch(s:SeekBar?){} }) })
        root.addView(section("ฝั่งที่ฉันเล่น"))
        val sideGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        listOf("auto" to "อัตโนมัติ", "white" to "ขาว", "black" to "ดำ").forEach { (value, label) ->
            sideGroup.addView(RadioButton(this).apply { text = label; tag = value; setTextColor(textColor); buttonTintList = android.content.res.ColorStateList.valueOf(selected); setPadding(8, 8, 14, 8) })
        }
        val savedSide = prefs.getString("player_side", "auto")
        for (i in 0 until sideGroup.childCount) if (sideGroup.getChildAt(i).tag == savedSide) (sideGroup.getChildAt(i) as RadioButton).isChecked = true
        sideGroup.setOnCheckedChangeListener { _, id -> prefs.edit().putString("player_side", sideGroup.findViewById<RadioButton>(id).tag as String).apply() }
        root.addView(sideGroup)
        root.addView(TextView(this).apply { text = "อัตโนมัติจะดูสีของหมากที่อยู่ด้านล่างกระดานตอนเริ่มเกม"; textSize = 13f; setTextColor(muted); setPadding(0, 0, 0, 8) })
        root.addView(option("ลูกศรคำแนะนำเฉพาะฝั่งเรา", "our_side_only", true))
        root.addView(option("แสดง Eval bar", "eval_bar", true))
        root.addView(option("Teacher mode / อธิบายเหตุผล", "teacher", true))
        root.addView(option("แสดง Top 3 moves", "top3", false))
        root.addView(option("รอภาพนิ่งก่อนวิเคราะห์", "stable_frame", true))
        root.addView(Button(this).apply { text="บันทึกและกลับ"; textSize=16f; setTextColor(Color.WHITE); background=rounded(selected,20); setOnClickListener{finish()} }, LinearLayout.LayoutParams(-1,60).apply{setMargins(0,20,0,0)})
        val scroll=ScrollView(this); scroll.addView(root); setContentView(scroll)
    }
    private fun section(s:String)=TextView(this).apply{text=s;textSize=18f;setTextColor(muted);setPadding(0,22,0,8)}
    private fun option(label:String,key:String,initial:Boolean): Switch { return Switch(this).apply{text=label;textSize=16f;setTextColor(textColor);isChecked=prefs.getBoolean(key,initial);setOnCheckedChangeListener{_,v->prefs.edit().putBoolean(key,v).apply()};setPadding(0,10,0,10)}}
    private fun rounded(color:Int,r:Int)=GradientDrawable().apply{setColor(color);cornerRadius=r.toFloat()}
}
