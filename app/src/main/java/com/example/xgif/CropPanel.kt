package com.example.xgif

import android.app.AlertDialog
import android.content.Context
import android.graphics.*
import android.os.Bundle
import android.view.*
import android.widget.*
import kotlin.math.*

class CropPanel(ctx: Context) : View(ctx) {
    private val d=resources.displayMetrics.density
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val panel=LinearLayout(ctx).apply { orientation=LinearLayout.VERTICAL }
    private val toggle=Button(ctx)
    private val summary=TextView(ctx).apply { textSize=13f; setTextColor(0xff14564c.toInt()) }
    private val viewport=CropViewport()
    private var layers=listOf<View>()
    private val presets=mutableListOf<Button>()
    private lateinit var horizontal:Button
    private lateinit var vertical:Button
    private lateinit var custom:Button
    private var srcW=0
    private var srcH=0
    private var targetW=0
    private var targetH=0
    private var auto=true
    private var box=CropBox()
    private var choice=CropRatio()
    private var enabledCrop=false
    private val ready get()=srcW>1 && srcH>1
    private val known get()=targetW>1 && targetH>1
    private val gridW get()=if(known)targetW else srcW
    private val gridH get()=if(known)targetH else srcH
    private val pxWidth get()=if(box.sideways)gridH else gridW
    private val pxHeight get()=if(box.sideways)gridW else gridH
    private val aspect get()=if(pxHeight>0)pxWidth.toFloat()/pxHeight else 0f
    private val ratio get()=choice.normalized(aspect)
    private var badge=""
    private var down=CropBox()
    private var dx=0f
    private var dy=0f
    private var corner=-1
    private var active=false
    private var multi=false
    private var span=0f
    private var moving=false
    private val slop=ViewConfiguration.get(ctx).scaledTouchSlop

    data class State(val box:CropBox,val choice:CropRatio,val enabled:Boolean)
    var beforeChange:()->Unit={}
    var afterChange:()->Unit={}
    fun snapshot()=State(box,choice,enabledCrop)
    fun applyState(s:State){
        box=s.box;choice=s.choice;enabledCrop=s.enabled
        viewport.reset()
        refresh()
    }
    private inline fun edit(change:()->Unit) {
        if(!isEnabled)return
        beforeChange();change();refresh();afterChange()
    }
    fun enableEditing(value:Boolean){
        isEnabled=value
        toggle.isEnabled=value
        fun apply(view:View){
            view.isEnabled=value
            if(view is ViewGroup)for(i in 0 until view.childCount)apply(view.getChildAt(i))
        }
        apply(panel)
    }
    private fun row()=LinearLayout(context).apply {
        gravity=Gravity.CENTER_VERTICAL
        panel.addView(this,-1,-2)
    }
    private fun LinearLayout.key(title:String,description:String=title,fn:()->Unit):Button {
        val button=Button(context).apply {
            text=title; textSize=13f; minWidth=0; minimumWidth=0
            contentDescription=description
            setPadding(0,0,0,0)
            setOnClickListener { if(this@CropPanel.isEnabled)fn() }
        }
        addView(button,LinearLayout.LayoutParams(0,-2,1f))
        return button
    }
    fun attach(parent: LinearLayout) {
        parent.addView(toggle)
        parent.addView(panel)
        toggle.setOnClickListener { edit { enabledCrop=!enabledCrop;viewport.reset() } }
        panel.addView(summary)
        row().apply {
            CropRatio.presets.forEach { option ->
                presets.add(key(option.label,"裁切比例 "+option.label) { choose(option) })
            }
        }
        row().apply {
            custom=key("自訂比例"){askRatio()}
            key("置中"){edit { box=box.centered();viewport.reset() }}
            key("回到 1×"){viewport.reset();transform()}
            key("重設全部"){edit { box=CropBox();choice=CropRatio();viewport.reset() }}
        }
        row().apply {
            key("右轉 90°"){edit { box=box.clockwise();choice=choice.turned();viewport.reset() }}
            horizontal=key("水平翻轉"){edit { box=box.mirrorX();viewport.reset() }}
            vertical=key("垂直翻轉"){edit { box=box.mirrorY();viewport.reset() }}
        }
        row().apply {
            addView(TextView(context).apply { text="微調 1 px";textSize=13f })
            key("←","裁切框左移一像素"){nudge(-1,0)}
            key("↑","裁切框上移一像素"){nudge(0,-1)}
            key("↓","裁切框下移一像素"){nudge(0,1)}
            key("→","裁切框右移一像素"){nudge(1,0)}
        }
        panel.addView(TextView(context).apply {
            text="單指拖四角裁切，拖框內移動。雙指縮放或平移只影響預覽。"
            textSize=12f
        })
        refresh()
    }

    private fun askRatio() {
        val line=LinearLayout(context).apply{
            gravity=Gravity.CENTER_VERTICAL
            setPadding((20*d).toInt(),(10*d).toInt(),(20*d).toInt(),0)
        }
        fun field(label:String,value:Int)=EditText(context).apply{
            hint=label;contentDescription=label
            inputType=android.text.InputType.TYPE_CLASS_NUMBER
            setSingleLine()
            if(value>0)setText(value.toString())
            setSelectAllOnFocus(true)
            line.addView(this,LinearLayout.LayoutParams(0,-2,1f))
        }
        val w=field("寬",choice.width)
        line.addView(TextView(context).apply{text=" : "})
        val h=field("高",choice.height)
        val dialog=AlertDialog.Builder(context).setTitle("自訂裁切比例").setView(line)
            .setPositiveButton("套用",null).setNegativeButton("取消",null).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val newRatio=CropRatio.parse(w.text.toString(),h.text.toString())
            if(newRatio==null){
                val invalid=if((w.text.toString().toIntOrNull() ?: 0) !in 1..9999)w else h
                invalid.error="請輸入 1 至 9999 的整數";invalid.requestFocus()
            }else{
                val fit=CropBox.fit(newRatio.normalized(aspect))
                if(fit.w*pxWidth<2f || fit.h*pxHeight<2f){
                    h.error="比例過於狹長，請調整寬高";h.requestFocus()
                }else{
                    choose(newRatio)
                    dialog.dismiss()
                }
            }
        }
    }
    private fun choose(value:CropRatio)=edit {
        choice=value
        box=box.refit(ratio)
        viewport.reset()
    }
    private fun nudge(x:Int,y:Int) {
        if(!ready)return
        val next=box.nudge(x,y,pxWidth,pxHeight)
        if(next==box) Toast.makeText(context,"已到畫面邊緣",Toast.LENGTH_SHORT).show()
        else edit { box=next }
    }

    fun bind(player:TextureView,still:ImageView) {
        layers=listOf(player,still)
        (still.parent as View).addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_->transform() }
    }
    fun source(w:Int,h:Int) {
        if(w<2 || h<2)return
        val previous=aspect
        srcW=w;srcH=h
        adapt(previous)
    }
    fun resolution(w:Int,h:Int,automatic:Boolean){
        val previous=aspect
        targetW=w;targetH=h;auto=automatic
        adapt(previous)
    }
    private fun adapt(previous:Float) {
        if(ready && ratio>0 && previous>0 && abs(aspect-previous)>.0001f){
            val w=min(box.w,ratio)
            val h=min(1f,w/ratio)
            box=box.copy(x=0f,y=0f,w=w,h=h).move(box.x+(box.w-w)/2,box.y+(box.h-h)/2)
        }
        refresh()
    }
    fun reset() {
        srcW=0;srcH=0;targetW=0;targetH=0;auto=true
        applyState(State(CropBox(),CropRatio(),false))
    }
    fun save(b:Bundle) {
        b.putFloatArray("cropBox",box.array())
        b.putInt("ratioW",choice.width);b.putInt("ratioH",choice.height)
        b.putBoolean("cropOn",enabledCrop)
        b.putInt("cropSrcW",srcW);b.putInt("cropSrcH",srcH)
        b.putInt("cropTargetW",targetW);b.putInt("cropTargetH",targetH)
        b.putBoolean("cropAuto",auto)
    }
    fun restore(b:Bundle) {
        val saved=CropBox.read(b.getFloatArray("cropBox")) ?: return
        srcW=b.getInt("cropSrcW");srcH=b.getInt("cropSrcH")
        targetW=b.getInt("cropTargetW");targetH=b.getInt("cropTargetH")
        auto=b.getBoolean("cropAuto",true)
        applyState(State(saved,CropRatio(b.getInt("ratioW"),b.getInt("ratioH")),b.getBoolean("cropOn")))
    }
    fun export()=box.takeIf { enabledCrop && it!=CropBox() }?.array()

    private fun mark(b:Button,chosen:Boolean) {
        b.backgroundTintList=android.content.res.ColorStateList.valueOf(
            if(chosen) 0xff155e50.toInt() else 0xffeaf2f0.toInt())
        b.setTextColor(if(chosen) Color.WHITE else 0xff164b42.toInt())
        b.isSelected=chosen
    }
    private fun refresh() {
        toggle.visibility=if(ready) VISIBLE else GONE
        toggle.text=if(enabledCrop)"停用裁切與旋轉 · "+choice.label else "裁切與旋轉"
        visibility=if(enabledCrop && ready) VISIBLE else GONE
        panel.visibility=visibility
        presets.forEachIndexed { i,b ->mark(b,CropRatio.presets[i]==choice) }
        if(::custom.isInitialized) {
            mark(custom,choice !in CropRatio.presets)
            mark(horizontal,box.flipX);mark(vertical,box.flipY)
        }
        transform()
    }
    private fun describe(){
        if(!ready || !enabledCrop)return
        val p=box.pixels(pxWidth,pxHeight)
        val prefix=if(auto || !known)"估計 " else ""
        badge="$prefix${p.width} × ${p.height} px"
        val scale=(viewport.zoom*100).roundToInt()
        val line="裁切 $badge  ·  ${box.turns*90}°  ·  預覽 $scale%\n左 ${p.x} px  ·  上 ${p.y} px"
        if(summary.text.toString()!=line)summary.text=line
    }

    /** The raw TextureView and FIT_XY still fill the stage. Apply fit, rotation and
     * reflection around their common centre; the crop overlay remains upright. */
    private fun transform() {
        if(!ready || layers.isEmpty())return
        val stage=layers.first().parent as View
        val sw=stage.width
        val sh=stage.height
        if(sw<=0 || sh<=0)return
        val shown=if(enabledCrop)box else CropBox()
        val displayAspect=if(enabledCrop)aspect else srcW.toFloat()/srcH
        viewport.layout(sw,sh,displayAspect)
        val sideways=shown.sideways
        val w=if(sideways)viewport.videoHeight else viewport.videoWidth
        val h=if(sideways)viewport.videoWidth else viewport.videoHeight
        // Android View scales in local axes before rotation.
        val mirrorH=if(sideways)shown.flipY else shown.flipX
        val mirrorV=if(sideways)shown.flipX else shown.flipY
        for(layer in layers){
            layer.rotation=shown.turns*90f
            layer.scaleX=(if(mirrorH)-w else w)/sw
            layer.scaleY=(if(mirrorV)-h else h)/sh
            layer.translationX=viewport.panX
            layer.translationY=viewport.panY
        }
        describe()
        invalidate()
    }
    private fun video():RectF {
        val left=(width-viewport.videoWidth)/2+viewport.panX
        val top=(height-viewport.videoHeight)/2+viewport.panY
        return RectF(left,top,left+viewport.videoWidth,top+viewport.videoHeight)
    }
    private fun area(v:RectF)=RectF(v.left+box.x*v.width(),v.top+box.y*v.height(),
        v.left+(box.x+box.w)*v.width(),v.top+(box.y+box.h)*v.height())
    override fun onDraw(c:Canvas) {
        if(!ready || !enabledCrop)return
        val v=video()
        val r=area(v)
        c.save();c.clipRect(v);c.clipOutRect(r);c.drawColor(0x99000000.toInt());c.restore()
        paint.style=Paint.Style.STROKE
        if(active) {
            paint.strokeWidth=d;paint.color=0xaaffffff.toInt()
            for(i in 1..2) {
                val x=r.left+r.width()*i/3
                val y=r.top+r.height()*i/3
                c.drawLine(x,r.top,x,r.bottom,paint);c.drawLine(r.left,y,r.right,y,paint)
            }
        }
        paint.color=0xff5affd9.toInt();paint.strokeWidth=2*d;c.drawRect(r,paint)
        paint.strokeWidth=4*d
        for(x in listOf(r.left,r.right)) for(y in listOf(r.top,r.bottom)) {
            c.drawLine(x,y,x+sign(r.centerX()-x)*min(14*d,r.width()/3),y,paint)
            c.drawLine(x,y,x,y+sign(r.centerY()-y)*min(14*d,r.height()/3),paint)
        }
        if(active || multi){
            val label=if(multi)"預覽 ${(viewport.zoom*100).roundToInt()}%" else badge
            paint.style=Paint.Style.FILL;paint.textSize=12*d;paint.color=0xd012243b.toInt()
            val half=paint.measureText(label)/2
            val cx=width/2f
            val top=if(dy<height/2)height-34*d else 8*d
            c.drawRoundRect(cx-half-10*d,top,cx+half+10*d,top+24*d,12*d,12*d,paint)
            paint.color=Color.WHITE
            c.drawText(label,cx-half,top+16*d,paint)
        }
    }

    private fun pinch(e:MotionEvent,first:Boolean) {
        val x=(e.getX(0)+e.getX(1))/2
        val y=(e.getY(0)+e.getY(1))/2
        val distance=hypot(e.getX(0)-e.getX(1),e.getY(0)-e.getY(1))
        if(!first && span>0f && distance>0f) {
            viewport.pinch(dx,dy,x,y,distance/span)
            transform()
        }
        dx=x;dy=y;span=distance
    }
    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(!isEnabled || !ready || !enabledCrop)return false
        val v=video()
        if(v.width()<=0f || v.height()<=0f)return false
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val r=area(v)
                val right=e.x>=r.centerX()
                val bottom=e.y>=r.centerY()
                val x=if(right)r.right else r.left
                val y=if(bottom)r.bottom else r.top
                corner=if(abs(e.x-x)<min(24*d,r.width()*.38f) && abs(e.y-y)<min(24*d,r.height()*.38f))
                    (if(right)1 else 0)+(if(bottom)2 else 0) else -1
                active=corner>=0 || r.contains(e.x,e.y)
                multi=false;moving=false
                down=box;dx=e.x;dy=e.y
                parent.requestDisallowInterceptTouchEvent(true)
                invalidate()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if(moving){ box=down;afterChange();moving=false;describe() }
                active=false;multi=true
                pinch(e,true);invalidate()
            }
            MotionEvent.ACTION_POINTER_UP -> span=0f
            MotionEvent.ACTION_MOVE -> {
                if(multi){
                    if(e.pointerCount==2)pinch(e,span==0f)
                }else if(active) {
                    if(!moving){
                        if(hypot(e.x-dx,e.y-dy)<slop)return true
                        beforeChange();moving=true
                    }
                    val x=(e.x-dx)/v.width()
                    val y=(e.y-dy)/v.height()
                    box=if(corner<0)down.move(x,y) else down.resize(corner%2==1,corner>=2,x,y,ratio)
                    describe();invalidate()
                }
            }
            MotionEvent.ACTION_CANCEL,MotionEvent.ACTION_UP -> {
                if(moving){
                    if(e.actionMasked==MotionEvent.ACTION_CANCEL)box=down
                    afterChange();describe()
                }else if(!multi && e.actionMasked==MotionEvent.ACTION_UP)performClick()
                active=false;multi=false;moving=false
                parent.requestDisallowInterceptTouchEvent(false)
                invalidate()
            }
        }
        return true
    }
    override fun performClick():Boolean { super.performClick();return true }
}
