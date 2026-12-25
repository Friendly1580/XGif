package com.example.xgif
import org.junit.Test
import org.junit.Assert.*

class CropBoxTest {
    @Test fun preservesPixelRatioAcrossOrientations() {
        for (video in listOf(16f/9,9f/16,1f)) for (target in listOf(1f,16f/9,9f/16,4f/3,3f/4)) {
            val r = target/video
            val initial = CropBox.fit(r)
            for(right in listOf(true,false)) for(bottom in listOf(true,false)) {
                val b = initial.resize(right,bottom,.4f,-.6f,r).move(-5f,5f)
                assertEquals(target,b.w/b.h*video,.0001f)
                assertEquals(0f,b.x,.0001f)
                assertEquals(1f,b.y+b.h,.0001f)
                assertEquals(b,CropBox.read(b.array()))
            }
        }
    }
    @Test fun freeCropAndCenter() {
        val box=CropBox().resize(false,false,.25f,.5f,0f)
        assertEquals(CropBox(.25f,.5f,.75f,.5f),box)
        assertEquals(CropBox(.125f,.25f,.75f,.5f),box.centered())
        assertTrue(runCatching { CropBox.read(floatArrayOf(.8f,0f,.5f,1f)) }.isFailure)
    }
}
