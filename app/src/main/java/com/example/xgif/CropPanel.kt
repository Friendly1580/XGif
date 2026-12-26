package com.example.xgif

import android.content.Context
import android.graphics.*
import android.view.*
import android.widget.*
import kotlin.math.*

class CropPanel(ctx: Context) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val names = listOf("自由","1:1","16:9","9:16","4:3","3:4")
    private val ratios = floatArrayOf(0f,1f,16f/9,9f/16,4f/3,3f/4)
    private val buttons = mutableListOf<Button>()
    private val panel = LinearLayout(ctx).apply { orientation=LinearLayout.VERTICAL; visibility=GONE }
    private val toggle = Button(ctx)
    private val menu = Spinner(ctx)
    private var aspect = 0f
    private var choice = 0
    private var box = CropBox()
    private val ratio get() = if(aspect>0) ratios[choice]/aspect else 0f
    private var down = CropBox()
    private var dx=0f
    private var dy=0f
    private var corner = -1
    private var active = false
    private var enabledCrop = false

    data class State(val box:CropBox,val choice:Int,val enabled:Boolean)
    var beforeChange:()->Unit={}
    var afterChange:()->Unit={}
    fun snapshot()=State(box,choice,enabledCrop)
    fun applyState(s:State){
        box=s.box;choice=s.choice;enabledCrop=s.enabled
        menu.setSelection(choice);refresh()
    }
    fun attach(parent: LinearLayout) {
        parent.addView(toggle)
        parent.addView(panel)
        toggle.setOnClickListener { beforeChange(); enabledCrop = !enabledCrop; refresh(); afterChange() }
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        panel.addView(row)
        row.addView(TextView(context).apply { text="裁切比例" })
        menu.adapter = ArrayAdapter(context,android.R.layout.simple_spinner_dropdown_item,
            listOf("自由裁切")+names.drop(1))
        menu.onItemSelectedListener = object: AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(p:AdapterView<*>?) {}
            override fun onItemSelected(p:AdapterView<*>?,v:View?,i:Int,id:Long) { if(i!=choice) choose(i) }
        }
        row.addView(menu,LinearLayout.LayoutParams(0,-2,1f))
        fun small(title: String, fn: ()->Unit) = Button(context).apply {
            text=title; textSize=13f; minWidth=0; minimumWidth=0
            setPadding(0,0,0,0); setOnClickListener { fn() }
        }
        row.addView(small("置中"){ beforeChange();box=box.centered();invalidate();afterChange() },(50*d).toInt(),-2)
        row.addView(small("重設"){ choose(0) },(50*d).toInt(),-2)
        val line = LinearLayout(context)
        panel.addView(line)
        names.forEachIndexed { i,name ->
            val b = small(name) { choose(i) }
            buttons.add(b)
            line.addView(b,LinearLayout.LayoutParams(0,-2,1f))
        }
        panel.addView(TextView(context).apply { text="拖動四角縮放，拖動框內移動位置"; textSize=12f })
        refresh()
    }
    fun source(w:Int,h:Int) {
        if(w<=0 || h<=0) return
        val next=w.toFloat()/h
        if (abs(next-aspect)>.001f && choice>0) {
            val r=ratios[choice]/next
            val nw=min(box.w,r)
            val nh=nw/r
            box=CropBox(w=nw,h=nh).move(box.x+(box.w-nw)/2, box.y+(box.h-nh)/2)
        }
        aspect=next
        refresh()
    }
    fun reset() { aspect=0f;enabledCrop=false;choose(0) }
    fun save(b:android.os.Bundle) {
        b.putFloatArray("cropBox",box.array());b.putInt("cropChoice",choice)
        b.putBoolean("cropOn",enabledCrop); b.putFloat("cropAspect",aspect)
    }
    fun restore(b:android.os.Bundle) {
        box=CropBox.read(b.getFloatArray("cropBox")) ?: return
        choice=b.getInt("cropChoice"); enabledCrop=b.getBoolean("cropOn")
        aspect=b.getFloat("cropAspect"); menu.setSelection(choice);refresh()
    }
    fun export() = box.takeIf { enabledCrop && it!=CropBox() }?.array()
    private fun choose(i:Int) {
        beforeChange()
        choice=i; menu.setSelection(i)
        box=CropBox.fit(ratio)
        refresh();afterChange()
    }
    private fun refresh() {
        toggle.visibility=if(aspect>0f) VISIBLE else GONE
        toggle.text=if(enabledCrop) "關閉裁切 · ${names[choice]}" else "裁切畫面"
        visibility=if(enabledCrop && aspect>0f) VISIBLE else GONE
        panel.visibility=visibility
        buttons.forEachIndexed { i,b ->
            b.backgroundTintList=android.content.res.ColorStateList.valueOf(if(i==choice) 0xff155e50.toInt() else 0xffeaf2f0.toInt())
            b.setTextColor(if(i==choice) Color.WHITE else 0xff164b42.toInt())
            b.isSelected=i==choice
        }
        invalidate()
    }
    private fun video():RectF {
        val w=min(width.toFloat(),height*aspect)
        val h=w/aspect
        return RectF((width-w)/2,(height-h)/2,(width+w)/2,(height+h)/2)
    }
    private fun area(v:RectF) = RectF(v.left+box.x*v.width(),v.top+box.y*v.height(),
        v.left+(box.x+box.w)*v.width(),v.top+(box.y+box.h)*v.height())
    override fun onDraw(c:Canvas) {
        if(aspect<=0f) return
        val v=video()
        val r=area(v)
        c.save(); c.clipRect(v);c.clipOutRect(r);c.drawColor(0x99000000.toInt());c.restore()
        paint.style=Paint.Style.STROKE; paint.strokeWidth=d;paint.color=0x99ffffff.toInt()
        for(i in 1..2) {
            val x=r.left+r.width()*i/3
            val y=r.top+r.height()*i/3
            c.drawLine(x,r.top,x,r.bottom,paint);c.drawLine(r.left,y,r.right,y,paint)
        }
        paint.color=0xff5affd9.toInt();paint.strokeWidth=2*d;c.drawRect(r,paint)
        paint.strokeWidth=4*d
        for(x in listOf(r.left,r.right)) for(y in listOf(r.top,r.bottom)) {
            c.drawLine(x,y,x+sign(r.centerX()-x)*min(14*d,r.width()/3),y,paint)
            c.drawLine(x,y,x,y+sign(r.centerY()-y)*min(14*d,r.height()/3),paint)
        }
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(!isEnabled || aspect<=0f) return false
        val v=video()
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val r=area(v)
                val right=e.x>=r.centerX()
                val bottom=e.y>=r.centerY()
                val x=if(right) r.right else r.left
                val y=if(bottom) r.bottom else r.top
                corner=if(abs(e.x-x)<min(24*d,r.width()*.38f) && abs(e.y-y)<min(24*d,r.height()*.38f))
                    (if(right) 1 else 0)+(if(bottom) 2 else 0) else -1
                if(corner<0 && !r.contains(e.x,e.y)) return false
                beforeChange();down=box; dx=e.x; dy=e.y; active=true
                parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> if(active) {
                val x=(e.x-dx)/v.width(); val y=(e.y-dy)/v.height()
                box=if(corner<0) down.move(x,y) else down.resize(corner%2==1,corner>=2,x,y,ratio)
                invalidate()
            }
            MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_UP -> {
                if(active) afterChange()
                active=false;parent.requestDisallowInterceptTouchEvent(false)
                if(e.actionMasked==MotionEvent.ACTION_UP) performClick()
            }
        }
        return true
    }
    override fun performClick():Boolean { super.performClick();return true }
}
