package com.example.xgif

/** Zero width denotes free cropping. The chosen ratio follows the rotated selection. */
data class CropRatio(val width:Int=0,val height:Int=0) {
    init { require((width==0 && height==0) || (width in 1..9999 && height in 1..9999)) }
    val label get()=if(width==0)"自由" else "$width:$height"
    fun turned()=CropRatio(height,width)
    fun normalized(aspect:Float)=if(width>0 && aspect>0f)width.toFloat()/height/aspect else 0f
    companion object {
        val presets=listOf(CropRatio(),CropRatio(1,1),CropRatio(16,9),CropRatio(9,16),CropRatio(4,3),CropRatio(3,4))
        fun parse(w:String,h:String):CropRatio? {
            val a=w.trim().toIntOrNull() ?: return null
            val b=h.trim().toIntOrNull() ?: return null
            return if(a in 1..9999 && b in 1..9999) CropRatio(a,b) else null
        }
    }
}
