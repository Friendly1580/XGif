package com.example.xgif

import kotlin.math.*

data class CropBox(val x: Float=0f, val y: Float=0f, val w: Float=1f, val h: Float=1f) {
    fun centered() = copy(x=(1-w)/2,y=(1-h)/2)
    fun move(dx: Float,dy: Float) = copy(x=(x+dx).coerceIn(0f,1-w),y=(y+dy).coerceIn(0f,1-h))
    fun resize(right: Boolean, bottom: Boolean, dx: Float, dy: Float, ratio: Float): CropBox {
        val ax = if (right) x else x+w
        val ay = if (bottom) y else y+h
        val mw = if (right) 1-ax else ax
        val mh = if (bottom) 1-ay else ay
        var nw = w + if (right) dx else -dx
        var nh = h + if (bottom) dy else -dy
        if (ratio>0f) {
            val cap = min(mw,mh*ratio)
            nw = (if (abs(dx)>abs(dy*ratio)) nw else nh*ratio).coerceIn(min(cap,max(.08f,.08f*ratio)),cap)
            nh = nw/ratio
        } else {
            nw = nw.coerceIn(min(.08f,mw),mw)
            nh = nh.coerceIn(min(.08f,mh),mh)
        }
        return CropBox(if(right) ax else max(0f,ax-nw),if(bottom) ay else max(0f,ay-nh),nw,nh)
    }
    fun array() = floatArrayOf(x,y,w,h)
    fun filter(): String {
        val (l,t,width,height) = array().map { "%.8f".format(java.util.Locale.US,it) }
        return "crop=trunc(iw*$width/2)*2:trunc(ih*$height/2)*2:trunc(iw*$l/2)*2:trunc(ih*$t/2)*2,"
    }
    companion object {
        fun fit(ratio: Float): CropBox = when {
            ratio<=0f -> CropBox()
            ratio>1 -> CropBox(h=1/ratio).centered()
            else -> CropBox(w=ratio).centered()
        }
        fun read(values: FloatArray?): CropBox? {
            if(values==null) return null
            require(values.size==4 && values.all { it in 0f..1f })
            val b = CropBox(values[0],values[1],values[2],values[3])
            require(b.w>0 && b.h>0 && b.x+b.w<=1.00001f && b.y+b.h<=1.00001f)
            return b
        }
    }
}
