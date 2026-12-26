package com.example.xgif

import org.junit.Assert.*
import org.junit.Test

class TimelineTest {
    @Test fun last266ms(){
        val lo=Timeline.parse("03:54.000")
        val hi=Timeline.parse("03:54.266")
        assertEquals(234000,lo)
        assertEquals(266,hi-lo)
        assertEquals(hi,Timeline.parse("234.266"))
        val (start,span)=Timeline.window(hi,372.4,234133.0,.5)
        assertEquals(hi.toDouble(),start+span,.001)
        assertTrue(start<lo)
    }
    @Test fun invalidTime(){
        for(v in listOf("1:60","1:1:1","-1.0","1.2345","1440:00.001"))assertEquals(-1,Timeline.parse(v))
    }
    @Test fun slide(){
        assertEquals(0 to 266,Timeline.move(234266,234000,234266,-300000))
        assertEquals(234000 to 234266,Timeline.move(234266,100,366,300000))
    }
    @Test fun zoom(){
        val (o,s)=Timeline.window(30000,100.0,3000.0,.25)
        assertEquals(200.0,s,.01)
        assertEquals(3000.0,o+s*.25,.01)
    }
    @Test fun reorderedFrames(){
        val pts=listOf(0,120,37,80,155)
        assertEquals(37,Timeline.adjacent(pts,80,false))
        assertEquals(120,Timeline.adjacent(pts,80,true))
        assertNull(Timeline.adjacent(pts,155,true))
    }
    @Test fun undoRedo(){
        val stack=EditStack<Pair<Int,Int>>()
        val a=0 to 100
        val b=1 to 80
        stack.record(a,b)
        assertEquals(a,stack.jump(b,false))
        assertEquals(b,stack.jump(a,true))
        stack.jump(b,false)
        stack.record(a,2 to 90)
        assertNull(stack.jump(a,true))
        stack.clear()
        assertNull(stack.jump(a,false))
    }
}
