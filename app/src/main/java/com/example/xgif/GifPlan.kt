package com.example.xgif

import java.util.Locale
import kotlin.math.*

internal data class GifQuality(val width:Int,val colors:Int,val mode:Int) {
    init { require(width in 100..720 && colors in setOf(32,64,128,256) && mode in 0..2) }
    val dither get()=listOf("sierra2_4a","bayer:bayer_scale=4","none")[mode]
    fun smaller(bytes:Long,limit:Long):GifQuality? {
        if(bytes<=limit || limit<=0)return null
        if(width==100 && colors==32 && mode==2)return null
        val scale=(sqrt(limit.toDouble()/bytes)*.94).coerceAtMost(.94)
        val nextWidth=max(100,(width*scale).toInt())
        return GifQuality(nextWidth,max(32,colors/2),min(2,mode+1))
    }
}

internal data class GifPlan(
    val quality:GifQuality, val fps:Int, val direction:Int, val loops:Int,
    val dedup:Boolean, val limit:Long
) {
    init {require(fps in 0..50 && direction in 0..2 && loops in 0..65535 && limit>=0)}
    fun filter(q:GifQuality,crop:String,sample:String):String {
        val scaler=if(q.mode==2)"bilinear" else "lanczos"
        return sample+crop+"scale=w='min(${q.width},iw)':h=-1:flags=$scaler"
    }
    val timing get()=if(fps==0)"setpts=PTS-STARTPTS" else "settb=AVTB,setpts=N/($fps*TB)"
    val delay get()=if(fps==0)"-1" else (100.0/fps).roundToInt().toString()
    fun estimate(bytes:Long,length:Int):Long =
        if(length<=3000) bytes else (800+(bytes-800).coerceAtLeast(1)*length/3000)
    fun sample(length:Int):String {
        if(length<=3000)return ""
        // Three one-second windows include the beginning, middle and end.
        val center=(length-1000)/2
        return "select='lt(t,1)+between(t,${SharedVideo.time(center)},${SharedVideo.time(center+1000)})+gte(t,${SharedVideo.time(length-1000)})',"
    }
    companion object {
        fun mb(bytes:Long):String=String.format(Locale.US,"%.2f MB",bytes/1000000.0)
    }
}
