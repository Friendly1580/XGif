package com.example.xgif

import org.junit.Assert.*
import org.junit.Test

class CropEditTest {
    @Test fun rotationFollowsTheSelectedContentAndSwapsMirrorAxes() {
        val first=CropBox(.125f,.25f,.5f,.25f,flipX=true)
        val next=first.clockwise()
        assertEquals(CropBox(.5f,.125f,.25f,.5f,1,false,true),next)
        assertEquals(first,next.clockwise().clockwise().clockwise())
        assertEquals(CropPixels(540,240,270,960),next.pixels(1080,1920))
    }
    @Test fun mirroredSelectionDoesNotJumpToDifferentContent() {
        val start=CropBox(.125f,.125f,.25f,.5f,3)
        assertEquals(CropPixels(400,30,160,120),start.mirrorX().pixels(640,240))
        assertEquals(CropPixels(80,90,160,120),start.mirrorY().pixels(640,240))
        assertEquals(start,start.mirrorX().mirrorY().mirrorX().mirrorY())
    }
    @Test fun pixelStepsUseExportResolutionAndClampAtEachEdge() {
        var box=CropBox(w=.5f,h=.5f,turns=3,flipY=true)
        repeat(550){i->
            box=box.nudge(1,1,1080,1920)
            assertEquals(CropPixels(minOf(540,i+1),i+1,540,960),box.pixels(1080,1920))
        }
        repeat(551){box=box.nudge(-1,-1,1080,1920)}
        assertEquals(CropPixels(0,0,540,960),box.pixels(1080,1920))
        assertTrue(box.flipY && box.turns==3)
    }
    @Test fun ratioAfterRotationAndResizePreservesTransforms() {
        val wide=CropRatio.parse("21","9")!!
        val vertical=wide.turned()
        assertEquals("9:21",vertical.label)
        val r=vertical.normalized(1080f/1920)
        val box=CropBox(turns=1,flipX=true).refit(r).resize(true,true,-.05f,-.1f,r)
        assertEquals(9f/21,box.w/box.h*1080/1920,.0001f)
        assertTrue(box.flipX && box.turns==1)
        assertEquals(1f,wide.normalized(21f/9),.0001f)
    }
    @Test fun invalidRatioIsRejected() {
        for(value in listOf("","0","-4","1.5","10000","abc","2147483648")){
            assertNull(CropRatio.parse("3",value))
            assertNull(CropRatio.parse(value,"2"))
        }
    }
    @Test fun savedEditsSurviveRoundTripAndRejectUnknownTransforms() {
        val edit=CropBox(.1f,.2f,.7f,.2f,3,true,true)
        assertEquals(edit,CropBox.read(edit.array()))
        assertNotEquals(edit,edit.copy(flipY=false))
        assertEquals(CropBox(),CropBox.read(floatArrayOf(0f,0f,1f,1f)))
        for(v in listOf(4f,-1f,.5f,Float.NaN)) {
            assertTrue(runCatching{CropBox.read(edit.array().also{it[4]=v})}.isFailure)
        }
        assertTrue(runCatching{CropBox.read(edit.array().also{it[6]=2f})}.isFailure)
    }
}
