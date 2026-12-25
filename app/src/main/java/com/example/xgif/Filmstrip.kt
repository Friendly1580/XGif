package com.example.xgif

import android.content.Context
import android.graphics.*
import android.view.*
import kotlin.math.*

object Cut {
    fun move(total: Int, lo: Int, hi: Int, left: Boolean, at: Int): Pair<Int,Int> {
        require(total > 0)
        val a = lo.coerceIn(0,total-1)
        val b = hi.coerceIn(a+1,total)
        return if (left) at.coerceIn(0,b-1) to b else a to at.coerceIn(a+1,total)
    }
}

class Filmstrip(context: Context) : View(context) {
    private val scale = resources.displayMetrics.density
    private val grip = 18f*scale
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val frames = arrayOfNulls<Bitmap>(9)
    private var duration = 0
    private var lo = 0
    private var hi = 0
    private var leftHandle = false
    private var offset = 0f
    private var dragging = false
    var onCut: (Int,Int,Int)->Unit = {_,_,_->}
    private val span get() = (width - 2*grip).coerceAtLeast(1f)
    private fun x(t: Int) = grip + span*(t.toFloat()/duration.coerceAtLeast(1))

    fun bind(total: Int, low: Int, high: Int) {
        duration = total
        lo = low.coerceIn(0,(total-1).coerceAtLeast(0))
        hi = if (total > 0) high.coerceIn(lo+1,total) else 0
        contentDescription = "剪輯範圍：${SharedVideo.time(lo)} 至 ${SharedVideo.time(hi)} 秒"
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        val w = span / frames.size
        val pad = 5*scale
        frames.forEachIndexed { i,b ->
            val l = grip + i*w
            val box = RectF(l,pad,l+w,h-pad)
            ink.color = if (i%2==0) 0xff344052.toInt() else 0xff283547.toInt()
            c.drawRect(box,ink)
            if (b != null) {
                val factor = max(w/b.width,box.height()/b.height)
                val dx = (w/factor/2).toInt().coerceAtLeast(1)
                val dy = (box.height()/factor/2).toInt().coerceAtLeast(1)
                val cx = b.width/2
                val cy = b.height/2
                c.drawBitmap(b, Rect(cx-dx,cy-dy,cx+dx,cy+dy),box,ink)
            }
        }
        if (duration <= 0) return
        val l=x(lo)
        val r=x(hi)
        ink.color=0xa6141927.toInt()
        c.drawRect(grip,pad,l,h-pad,ink)
        c.drawRect(r,pad,width-grip,h-pad,ink)
        ink.color=0xff56efd0.toInt()
        c.drawRect(l,pad,r,pad+3*scale,ink)
        c.drawRect(l,h-pad-3*scale,r,h-pad,ink)
        for (center in listOf(l-grip/2,r+grip/2)) {
            ink.color=0xff56efd0.toInt()
            c.drawRoundRect(center-grip/2,0f,center+grip/2,h,5*scale,5*scale,ink)
            ink.color=0xff093831.toInt()
            c.drawRoundRect(center-1.5f*scale,h*.32f,center+1.5f*scale,h*.68f,scale,scale,ink)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (duration <= 0 || !isEnabled) return false
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val l=x(lo)
                val r=x(hi)
                leftHandle = e.x <= (l+r)/2
                val edge = if(leftHandle) l else r
                val center = edge + (if(leftHandle) -grip/2 else grip/2)
                dragging = abs(e.x-center) <= 28*scale
                if (!dragging) return false
                offset = e.x-edge
                parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_CANCEL -> {
                dragging=false
                parent.requestDisallowInterceptTouchEvent(false)
                return true
            }
        }
        if (!dragging) return false
        val at = ((e.x-offset-grip)/span*duration).roundToInt()
        val (a,b) = Cut.move(duration,lo,hi,leftHandle,at)
        onCut(a,b,if(leftHandle) a else b-1)
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            dragging=false
            parent.requestDisallowInterceptTouchEvent(false)
            performClick()
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}
