package com.example.xgif

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.*

internal class GifOptions(
    private val root:LinearLayout,private val controls:MutableList<View>,
    private val fpsGroup:LinearLayout,private val saved:Bundle?
) {
    private val a=root.context
    private val density=a.resources.displayMetrics.density
    private fun row()=LinearLayout(a).apply{
        gravity=android.view.Gravity.CENTER_VERTICAL
        root.addView(this,-1,-2)
    }
    private fun select(label:String,items:List<String>,initial:Int=0):Spinner {
        val line=row()
        line.addView(TextView(a).apply{text=label;textSize=14f},(88*density).toInt(),-2)
        return Spinner(a).apply{
            adapter=ArrayAdapter(a,android.R.layout.simple_spinner_dropdown_item,items)
            setSelection(saved?.getInt(label,initial) ?: initial)
            controls.add(this)
            line.addView(this,LinearLayout.LayoutParams(0,(50*density).toInt(),1f))
            tag=label
        }
    }
    private fun input(name:String,default:String)=EditText(a).apply{
        hint=name;contentDescription=name;tag=name
        inputType=InputType.TYPE_CLASS_NUMBER
        setText(saved?.getString(name) ?: default)
        setSingleLine()
        controls.add(this);root.addView(this,-1,-2)
    }
    private fun Spinner.watch(block:(Int)->Unit){
        block(selectedItemPosition)
        onItemSelectedListener=object:AdapterView.OnItemSelectedListener{
            override fun onItemSelected(parent:AdapterView<*>?,v:View?,pos:Int,id:Long){block(pos)}
            override fun onNothingSelected(parent:AdapterView<*>?){}
        }
    }
    private val original=CheckBox(a).apply{
        text="原片速度 · 保留每幀時間";isChecked=saved?.getBoolean("nativeSpeed") ?: false
        controls.add(this);root.addView(this)
        fpsGroup.visibility=if(isChecked)View.GONE else View.VISIBLE
        setOnCheckedChangeListener{_,checked->fpsGroup.visibility=if(checked)View.GONE else View.VISIBLE}
    }
    private val direction=select("播放方向",listOf("正向","倒放","來回 · 不重複首尾"))
    private val loop=select("播放次數",listOf("無限循環","只播一次","自訂次數"))
    private val count=input("總播放次數（2–65535）","3")
    private val quality=select("壓縮模式",listOf("高畫質","平衡","小容量"))
    private val colors=select("色彩上限",listOf("256 色","128 色","64 色","32 色"))
    private val cap=select("容量上限",listOf("不限","5 MB","10 MB","20 MB","自訂 MB"))
    private val size=input("上限（1–500 MB）","8")
    private val help=TextView(a).apply{textSize=13f;root.addView(this,-1,-2)}
    private val merge=CheckBox(a).apply{
        text="合併連續相同幀 · 保留停留時間"
        isChecked=saved?.getBoolean("dedup",true) ?: true
        root.addView(this);controls.add(this)
    }
    init {
        loop.watch{count.visibility=if(it==2)View.VISIBLE else View.GONE}
        cap.watch{
            size.visibility=if(it==4)View.VISIBLE else View.GONE
            help.text=if(it==0)"以目前設定輸出，估算值僅供參考。"
                else "超過上限會逐步降低寬度、色數及畫質，保留播放時間；仍超標則不儲存。"
        }
    }
    fun save(out:Bundle){
        for(s in listOf(direction,loop,quality,colors,cap))out.putInt(s.tag.toString(),s.selectedItemPosition)
        for(v in listOf(count,size))out.putString(v.tag.toString(),v.text.toString())
        out.putBoolean("nativeSpeed",original.isChecked)
        out.putBoolean("dedup",merge.isChecked)
    }
    fun put(intent:Intent){
        val times=when(loop.selectedItemPosition){
            0->0
            1->1
            else->count.text.toString().toIntOrNull()?.takeIf{it in 2..65535} ?: error("請輸入 2–65535 次。")
        }
        val mb=when(val i=cap.selectedItemPosition){
            4->size.text.toString().toIntOrNull()?.takeIf{it in 1..500} ?: error("請輸入 1–500 MB。")
            else->listOf(0,5,10,20)[i]
        }
        if(original.isChecked)intent.putExtra("fps",0)
        intent.putExtra("direction",direction.selectedItemPosition).putExtra("loops",times)
            .putExtra("colors",256 shr colors.selectedItemPosition).putExtra("quality",quality.selectedItemPosition)
            .putExtra("dedup",merge.isChecked).putExtra("limit",mb*1000000L)
    }
}
