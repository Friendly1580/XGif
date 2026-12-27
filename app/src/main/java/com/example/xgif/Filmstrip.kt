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
    private val rulerColor = if (ThemeMode.dark(context)) 0xffb7d7d4.toInt() else 0xff49645f.toInt()
    private val scale = resources.displayMetrics.density
    private val grip = 18f*scale
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    var frames = arrayOfNulls<Bitmap>(9)
    var request:()->Unit={}
    fun samples()=PreviewPlan.samples(duration,origin,sizeMs,
        if(sizeMs>=duration)9 else if(width/scale>520)18 else 12)
    private val update=Runnable{request()}
    private var duration = 0
    private var lo = 0
    private var hi = 0
    var onCut: (Int,Int,Int)->Unit = {_,_,_->}
    var edit: (Boolean)->Unit = {}
    var locate: (Int)->Unit = {}
    private var head=0
    private var origin=0.0
    private var sizeMs=1.0
    private val span get()=(width-2*grip).coerceAtLeast(1f)
    private fun x(t:Int)=grip+((t-origin)/sizeMs*span).toFloat()
    private fun viewWindow(size:Double,anchor:Double,fraction:Double){
        if(duration<=0)return
        val (o,s)=Timeline.window(duration,size,anchor,fraction)
        origin=o;sizeMs=s;invalidate()
        removeCallbacks(update);postDelayed(update,100)
    }
    fun fit(all:Boolean=false) {
        viewWindow(if(all) duration.toDouble() else (hi-lo)*1.4,(lo+hi)*.5,.5)
    }
    fun point(t:Int,follow:Boolean=false){
        head=t
        if(follow && (t<origin || t>origin+sizeMs)) viewWindow(sizeMs,t.toDouble(),.2)
        invalidate()
    }
    fun bind(total:Int,low:Int,high:Int) {
        if(duration!=total){origin=0.0;sizeMs=max(1,total).toDouble()}
        duration=total
        lo=low.coerceIn(0,max(0,total-1))
        hi=if(total>0) high.coerceIn(lo+1,total) else 0
        contentDescription="剪輯範圍：$lo 至 $hi 毫秒"
        invalidate()
    }
    private val topPx=32*scale
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh)
        removeCallbacks(update);postDelayed(update,80)
    }
    override fun onDraw(c:Canvas){
        if(duration<=0)return
        val h=height.toFloat()-4*scale
        val w=span/frames.size
        ink.textSize=10*scale
        ink.textAlign=Paint.Align.CENTER
        ink.color=rulerColor
        val step=listOf(5,10,20,50,100,200,500,1000,2000,5000,10000,15000,30000,60000,120000,300000,600000,1800000,3600000,10800000,43200000,86400000)
            .firstOrNull{it>=sizeMs*78*scale/span} ?: duration
        var tick=(origin/step).toInt()*step
        while(tick<=origin+sizeMs){
            val px=x(tick)
            if(px>=grip){
                val label=if(step<1000) "%02d:%02d.%03d".format(java.util.Locale.US,tick/60000,tick/1000%60,tick%1000)
                    else "%02d:%02d".format(java.util.Locale.US,tick/60000,tick/1000%60)
                val half=ink.measureText(label)/2
                c.drawText(label,px.coerceIn(half,max(half,width-half)),14*scale,ink)
                c.drawRect(px-scale,20*scale,px+scale,topPx,ink)
            }
            for(i in 1..4){
                val p=x(tick+step*i/5)
                if(p in grip..width-grip)c.drawRect(p,26*scale,p+scale,topPx,ink)
            }
            tick+=step
        }
        for(i in frames.indices){
            val l=grip+i*w
            val box=RectF(l,topPx,l+w,h)
            ink.color=0xff283547.toInt()
            c.drawRect(box,ink)
            val b=frames[i] ?: continue
            val factor=max(w/b.width,box.height()/b.height)
            c.save();c.clipRect(box)
            c.scale(factor,factor,box.centerX(),box.centerY())
            c.drawBitmap(b,box.centerX()-b.width/2f,box.centerY()-b.height/2f,ink)
            c.restore()
        }
        val l=x(lo);val r=x(hi)
        c.save();c.clipRect(grip,topPx,width-grip,h)
        ink.color=0xa6141927.toInt()
        if(l>grip)c.drawRect(grip,topPx,l,h,ink)
        if(r<width-grip)c.drawRect(r,topPx,width-grip,h,ink)
        ink.color=0xff56efd0.toInt()
        c.drawRect(l,topPx,r,topPx+3*scale,ink)
        c.drawRect(l,h-3*scale,r,h,ink)
        c.restore()
        for(center in listOf(l-grip/2,r+grip/2)){
            if(center !in grip/2..width-grip/2)continue
            ink.color=0xff56efd0.toInt()
            c.drawRoundRect(center-grip/2,topPx-3*scale,center+grip/2,h+3*scale,5*scale,5*scale,ink)
            ink.color=0xff093831.toInt()
            c.drawRect(center-scale,topPx+14*scale,center+scale,h-14*scale,ink)
        }
        val p=x(head)
        if(p in grip..width-grip){
            ink.color=0xffffbb51.toInt()
            c.drawRect(p-scale,topPx-6*scale,p+scale,h,ink)
            c.drawCircle(p,topPx-6*scale,4*scale,ink)
        }
    }

    private var mode=0
    private var downX=0f
    private var initial=0.0
    private var a=0
    private var b=0
    private var moved=false
    private val pinch=ScaleGestureDetector(context,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
        override fun onScale(d:ScaleGestureDetector):Boolean{
            val f=((d.focusX-grip)/span).coerceIn(0f,1f).toDouble()
            viewWindow(sizeMs/d.scaleFactor,origin+sizeMs*f,f)
            return true
        }
    })
    override fun onTouchEvent(e:MotionEvent):Boolean{
        if(duration<=0 || !isEnabled)return false
        pinch.onTouchEvent(e)
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{
                parent.requestDisallowInterceptTouchEvent(true)
                downX=e.x;initial=origin;a=lo;b=hi;moved=false
                val l=x(a);val r=x(b)
                mode=when{
                    e.y<topPx -> 0
                    l>=grip && e.x in l-grip*1.5f..min(l+4*scale,(l+r)/2) -> 1
                    r<=width-grip && e.x in max(r-4*scale,(l+r)/2)..r+grip*1.5f -> 2
                    e.x in l..r -> 3
                    else -> 0
                }
                edit(true)
            }
            MotionEvent.ACTION_POINTER_DOWN -> mode=4
            MotionEvent.ACTION_MOVE -> if(mode!=4){
                val dx=e.x-downX
                if(!moved && abs(dx)<2*scale)return true
                moved=true
                val dt=(dx/span*sizeMs).roundToInt()
                if(mode==0)viewWindow(sizeMs,initial-dt,0.0)
                else {
                    val (low,high)=if(mode==3)Timeline.move(duration,a,b,dt)
                        else Cut.move(duration,a,b,mode==1,(if(mode==1)a else b)+dt)
                    if(low!=lo || high!=hi)onCut(low,high,if(mode==2)high else low)
                }
            }
            MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->{
                parent.requestDisallowInterceptTouchEvent(false)
                edit(false)
                if(e.actionMasked==MotionEvent.ACTION_UP && mode!=4 && !moved){
                    locate((origin+(downX-grip)/span*sizeMs).roundToInt().coerceIn(lo,hi))
                    performClick()
                }
            }
        }
        return true
    }
    override fun performClick():Boolean {super.performClick();return true}
}
