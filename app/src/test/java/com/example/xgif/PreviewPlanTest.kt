package com.example.xgif

import org.junit.Assert.*
import org.junit.Test

class PreviewPlanTest {
    @Test fun lastClip(){
        val times=PreviewPlan.samples(234266,234000.0,266.0,12)
        assertEquals(12,times.distinct().size)
        assertTrue(times.all{it in 234000..234265})
    }
    @Test fun priority(){
        assertEquals(listOf(80,50,10),PreviewPlan.priority(listOf(10,50,80,80),75))
    }
    @Test fun tinyClip(){
        assertEquals(listOf(0),PreviewPlan.samples(1,0.0,1.0,18).distinct())
    }
    @Test fun adjacentWindowsReuse(){
        val a=PreviewPlan.samples(10000,1000.0,3600.0,12)
        val b=PreviewPlan.samples(10000,1300.0,3600.0,12)
        assertEquals(11,a.intersect(b.toSet()).size)
    }
    @Test fun audio(){
        assertEquals(0f,PreviewPlan.volume(75,true),0f)
        assertEquals(.75f,PreviewPlan.volume(75,false),0f)
    }
    @Test fun clippedBuffer(){
        assertEquals(266,PreviewPlan.buffered(234266,266,false))
        assertEquals(266,PreviewPlan.buffered(0,266,true))
        assertEquals(0,PreviewPlan.buffered(-1,266,false))
    }
    @Test fun backoff(){
        assertEquals(800L,PreviewPlan.retryDelay(0))
        assertEquals(2000L,PreviewPlan.retryDelay(1))
        assertNull(PreviewPlan.retryDelay(2))
    }
    @Test fun remember(){
        assertFalse(PreviewPlan.preferLocal("stream",true,true))
        assertTrue(PreviewPlan.preferLocal("local",false,true))
        assertTrue(PreviewPlan.preferLocal("stream",false,false))
        assertTrue(PreviewPlan.preferLocal(null,true,true))
    }
}
