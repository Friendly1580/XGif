package com.example.xgif

import kotlin.math.*

internal object PreviewPlan {
    fun samples(total:Int, start:Double, span:Double, slots:Int):List<Int> {
        if(total<=0 || slots<=0)return emptyList()
        val quantum=max(1.0,span/slots/3).roundToInt()
        return List(slots){i->
            (((start+(i+.5)*span/slots)/quantum).roundToInt()*quantum).coerceIn(0,total-1)
        }
    }
    fun priority(times:List<Int>,cursor:Int)=times.distinct().sortedBy{abs(it-cursor)}
    fun volume(level:Int,muted:Boolean)=if(muted)0f else level.coerceIn(0,100)/100f
    fun buffered(value:Long,limit:Int,local:Boolean)=
        if(local)limit else value.coerceIn(0L,limit.toLong()).toInt()
    fun retryDelay(failures:Int)=when(failures){0->800L;1->2000L;else->null}
    fun preferLocal(pref:String?,bili:Boolean,online:Boolean)=
        !online || pref=="local" || (pref!="stream" && bili)
}
