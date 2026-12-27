package com.example.xgif

import android.content.Context
import android.os.Bundle

/** Only the export options are remembered; never the link, output name or edit range. */
internal class ExportPrefs(ctx:Context) {
    private val data=ctx.getSharedPreferences("export_options",Context.MODE_PRIVATE)
    var enabled:Boolean
        get()=data.getBoolean("remember",true)
        set(value) {
            val editor=data.edit()
            if(!value)editor.clear()
            editor.putBoolean("remember",value).apply()
        }

    fun read()=Bundle().apply {
        if(enabled)for((key,v) in data.all)when(v){
            is Int->putInt(key,v)
            is Boolean->putBoolean(key,v)
            is String->putString(key,v)
        }
    }
    fun write(mode:Int,width:Int,fps:Int,options:GifOptions) {
        if(!enabled)return
        val values=Bundle()
        options.save(values)
        val editor=data.edit().putInt("mode",mode).putInt("gifWidthValue",width).putInt("gifFpsValue",fps)
        @Suppress("DEPRECATION")
        for(k in values.keySet())when(val v=values.get(k)){
            is Int->if(v>=0)editor.putInt(k,v)
            is Boolean->editor.putBoolean(k,v)
            is String->if(v.length<=5 && v.toIntOrNull()!=null)editor.putString(k,v) else editor.remove(k)
        }
        editor.apply()
    }
}
