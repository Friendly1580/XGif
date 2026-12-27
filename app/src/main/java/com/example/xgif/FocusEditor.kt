package com.example.xgif

import android.content.res.Configuration
import android.view.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.*

internal class FocusEditor(
    private val a:ComponentActivity, private val editor:LinearLayout,
    private val stage:FrameLayout, private val toggle:Button
) {
    private val host get()=a.findViewById<FrameLayout>(android.R.id.content)
    private val layout=LinearLayout(a).apply{
        setBackgroundColor(0xfff5f8f8.toInt())
        isClickable=true
        isFocusableInTouchMode=true
    }
    private val scroll=ScrollView(a)
    private val top=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL}
    private val slot=editor.parent as LinearLayout
    private var index=0
    private val stageParams=stage.layoutParams
    private val editorParams=editor.layoutParams
    private var oldOrientation=0
    private val bars=WindowCompat.getInsetsController(a.window,a.window.decorView)
    private val back=object:OnBackPressedCallback(false){
        override fun handleOnBackPressed(){close()}
    }
    init {
        a.onBackPressedDispatcher.addCallback(a,back)
        toggle.setOnClickListener{open()}
        val buttons=LinearLayout(a)
        fun button(name:String,fn:()->Unit){
            buttons.addView(Button(a).apply{
                text=name;textSize=12f;setPadding(0,0,0,0)
                setOnClickListener{fn()}
            },LinearLayout.LayoutParams(0,-2,1f))
        }
        button("直向"){a.requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT}
        button("橫向"){a.requestedOrientation=android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE}
        button("返回"){close()}
        top.addView(buttons)
        layout.addView(top)
        layout.addView(scroll)
        layout.addOnLayoutChangeListener{_,l,t,r,b,_,_,_,_->
            if(r>l && b>t)arrange(r-l>b-t)
        }
        ViewCompat.setOnApplyWindowInsetsListener(layout){v,insets->
            val cut=insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            v.setPadding(cut.left,cut.top,cut.right,cut.bottom)
            insets
        }
    }
    private fun arrange(wide:Boolean){
        val dir=if(wide)LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if(layout.orientation==dir && (top.layoutParams as LinearLayout.LayoutParams).weight>0)return
        layout.orientation=dir
        top.layoutParams=if(wide)LinearLayout.LayoutParams(0,-1,1.2f) else LinearLayout.LayoutParams(-1,0,.43f)
        scroll.layoutParams=if(wide)LinearLayout.LayoutParams(0,-1,1f) else LinearLayout.LayoutParams(-1,0,.57f)
    }
    private fun open(){
        if(back.isEnabled || stage.visibility!=View.VISIBLE)return
        oldOrientation=a.requestedOrientation
        index=slot.indexOfChild(editor)
        slot.removeView(editor);editor.removeView(stage)
        top.addView(stage,LinearLayout.LayoutParams(-1,0,1f))
        scroll.addView(editor,-1,-2)
        toggle.visibility=View.GONE
        arrange(a.resources.configuration.orientation==Configuration.ORIENTATION_LANDSCAPE)
        host.addView(layout,-1,-1)
        layout.requestFocus()
        scroll.scrollTo(0,0)
        bars.systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
        back.isEnabled=true
    }
    fun close(){
        if(!back.isEnabled)return
        back.isEnabled=false
        host.removeView(layout);top.removeView(stage);scroll.removeView(editor)
        editor.addView(stage,0,stageParams);slot.addView(editor,index,editorParams)
        toggle.visibility=View.VISIBLE
        bars.show(WindowInsetsCompat.Type.systemBars())
        bars.systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
        a.requestedOrientation=oldOrientation
    }
}
