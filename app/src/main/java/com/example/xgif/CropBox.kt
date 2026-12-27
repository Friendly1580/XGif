package com.example.xgif

import kotlin.math.*

data class CropPixels(val x:Int, val y:Int, val width:Int, val height:Int)

/** Coordinates always refer to what is visible: rotate clockwise, mirror, then crop. */
data class CropBox(
    val x:Float=0f, val y:Float=0f, val w:Float=1f, val h:Float=1f,
    val turns:Int=0, val flipX:Boolean=false, val flipY:Boolean=false
) {
    val sideways get()=turns % 2 != 0
    fun clockwise() = CropBox((1-y-h).coerceAtLeast(0f),x,h,w,(turns+1)%4,flipY,flipX)
    fun mirrorX() = copy(x=(1-w-x).coerceAtLeast(0f),flipX=!flipX)
    fun mirrorY() = copy(y=(1-h-y).coerceAtLeast(0f),flipY=!flipY)
    fun refit(ratio:Float)=fit(ratio).copy(turns=turns,flipX=flipX,flipY=flipY)

    // width and height are in displayed orientation, not the thumbnail grid.
    fun pixels(width:Int,height:Int):CropPixels {
        require(width>=2 && height>=2)
        if(w==1f && h==1f) return CropPixels(0,0,width,height)
        fun extent(n:Int,part:Float)=(part.toDouble()*n/2).roundToInt().coerceIn(1,n/2)*2
        val pw=extent(width,w)
        val ph=extent(height,h)
        return CropPixels((x.toDouble()*width).roundToInt().coerceIn(0,width-pw),
            (y.toDouble()*height).roundToInt().coerceIn(0,height-ph),pw,ph)
    }
    fun nudge(dx:Int,dy:Int,width:Int,height:Int):CropBox {
        val p=pixels(width,height)
        val px=(p.x+dx).coerceIn(0,width-p.width)
        val py=(p.y+dy).coerceIn(0,height-p.height)
        if(px==p.x && py==p.y)return this
        return copy(x=px.toFloat()/width,y=py.toFloat()/height,
            w=p.width.toFloat()/width,h=p.height.toFloat()/height)
    }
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
        return copy(x=if(right) ax else max(0f,ax-nw),y=if(bottom) ay else max(0f,ay-nh),
            w=nw.coerceAtMost(1f),h=nh.coerceAtMost(1f))
    }
    fun array() = floatArrayOf(x,y,w,h,turns.toFloat(),if(flipX)1f else 0f,if(flipY)1f else 0f)
    companion object {
        fun fit(ratio: Float): CropBox = when {
            ratio<=0f -> CropBox()
            ratio>1 -> CropBox(h=1/ratio).centered()
            else -> CropBox(w=ratio).centered()
        }
        fun read(values: FloatArray?): CropBox? {
            if(values==null) return null
            require((values.size==4 || values.size==7) && values.take(4).all { it in 0f..1f })
            if(values.size==7) {
                require(values[4] in 0f..3f && values[4]%1f==0f)
                require(values.drop(5).all{ it==0f || it==1f })
            }
            val b = CropBox(values[0],values[1],values[2],values[3],
                values.getOrNull(4)?.toInt() ?: 0,values.getOrNull(5)==1f,values.getOrNull(6)==1f)
            require(b.w>0 && b.h>0 && b.x+b.w<=1.00001f && b.y+b.h<=1.00001f)
            return b
        }
    }
}
