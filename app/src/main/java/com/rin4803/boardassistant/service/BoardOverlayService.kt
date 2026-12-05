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
            if (i?.action == ACTION_BOARD) view.update(i.getFloatExtra("left", -1f), i.getFloatExtra("top", -1f), i.getFloatExtra("right", -1f), i.getFloatExtra("bottom", -1f), i.getIntExtra("size", 0), i.getFloatExtra("detectionConfidence", 0f), i.getIntExtra("stableFrames", 0), i.getBooleanExtra("piecesComplete", false), i.getFloatExtra("piecesConfidence", 0f), i.getIntExtra("unknownSquares", 64))
            if (i?.action == ACTION_ANALYSIS) view.setAnalysis(i.getFloatExtra("left", -1f), i.getFloatExtra("top", -1f), i.getFloatExtra("right", -1f), i.getFloatExtra("bottom", -1f), i.getStringArrayListExtra("moves") ?: arrayListOf())
        }
    }
    override fun onCreate() {
        super.onCreate(); wm = getSystemService(WINDOW_SERVICE) as WindowManager; view = BoardView(this)
        val p = WindowManager.LayoutParams(-1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, -3)
        wm.addView(view, p); registerReceiver(receiver, IntentFilter().apply { addAction(ACTION_BOARD); addAction(ACTION_ANALYSIS) }, RECEIVER_NOT_EXPORTED)
    }
    override fun onDestroy() { unregisterReceiver(receiver); wm.removeView(view); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null
    private class BoardView(c: Context) : View(c) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG); private var rect = RectF(); private var label = "กำลังค้นหากระดานอัตโนมัติ"
        private var moves: List<String> = emptyList()
        private var analysisRect = RectF()
        fun update(l:Float,t:Float,r:Float,b:Float,size:Int,confidence:Float,stable:Int,complete:Boolean,pieceConfidence:Float,unknown:Int) {
            rect = if (l >= 0) RectF(l,t,r,b) else RectF()
            if (rect.isEmpty) { moves = emptyList(); analysisRect = RectF() }
            label = when {
                size <= 0 -> "ยังไม่พบกระดาน • กำลังค้นหาอัตโนมัติ"
                !complete -> "พบกระดาน ${size}×${size} • รออ่านหมาก (${unknown} ช่องไม่ชัด)"
                else -> "อ่านหมากแล้ว • %.0f%% • ภาพนิ่ง $stable เฟรม".format(pieceConfidence * 100)
            }
            invalidate()
        }
        fun setAnalysis(l:Float,t:Float,r:Float,b:Float,newMoves:ArrayList<String>) { analysisRect = if (l >= 0) RectF(l,t,r,b) else RectF(); moves = newMoves.filter { it.length >= 4 }; invalidate() }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas); paint.style=Paint.Style.STROKE; paint.strokeWidth=3.dp(); paint.color=0xFF10B981.toInt()
            if(!rect.isEmpty) { canvas.drawRect(rect,paint); for(i in 1 until 8){ val x=rect.left+rect.width()*i/8f; val y=rect.top+rect.height()*i/8f; canvas.drawLine(x,rect.top,x,rect.bottom,paint); canvas.drawLine(rect.left,y,rect.right,y,paint) } }
            val arrowRect = if (!analysisRect.isEmpty) analysisRect else rect
            if (!arrowRect.isEmpty) drawArrows(canvas, arrowRect)
            paint.style=Paint.Style.FILL; paint.textSize=14.dp(); paint.color=Color.WHITE; canvas.drawText(label, 18.dp(), 34.dp(), paint)
        }
        private fun drawArrows(canvas: Canvas, board: RectF) {
            for ((index, move) in moves.take(3).withIndex()) {
                val from = squarePoint(board, move.substring(0, 2)); val to = squarePoint(board, move.substring(2, 4))
                paint.color = if (index == 0) 0xFF2196F3.toInt() else 0xFF64B5F6.toInt(); paint.style = Paint.Style.STROKE; paint.strokeWidth = (if (index == 0) 8 else 5).dp(); paint.strokeCap = Paint.Cap.ROUND
                canvas.drawLine(from.first, from.second, to.first, to.second, paint)
                val angle = kotlin.math.atan2((to.second - from.second).toDouble(), (to.first - from.first).toDouble())
                val size = 18.dp().toDouble(); val left = Pair(to.first.toDouble() - size * kotlin.math.cos(angle - .5), to.second.toDouble() - size * kotlin.math.sin(angle - .5)); val right = Pair(to.first.toDouble() - size * kotlin.math.cos(angle + .5), to.second.toDouble() - size * kotlin.math.sin(angle + .5))
                val path = Path().apply { moveTo(to.first, to.second); lineTo(left.first.toFloat(), left.second.toFloat()); lineTo(right.first.toFloat(), right.second.toFloat()); close() }; paint.style = Paint.Style.FILL; canvas.drawPath(path, paint)
            }
        }
        private fun squarePoint(board: RectF, square: String): Pair<Float, Float> { val col = square[0] - 'a'; val row = 8 - (square[1] - '0'); return Pair(board.left + board.width() * (col + .5f) / 8f, board.top + board.height() * (row + .5f) / 8f) }
        private fun Int.dp()=(this*resources.displayMetrics.density).roundToInt().toFloat()
    }
    companion object { const val ACTION_BOARD="com.rin4803.boardassistant.BOARD_RESULT"; const val ACTION_ANALYSIS="com.rin4803.boardassistant.ANALYSIS_RESULT" }
}
