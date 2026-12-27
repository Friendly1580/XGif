package com.example.xgif

import org.junit.Assert.*
import org.junit.Test

class OutputPolicyTest {
    @Test fun blankNamesAndMixedSuffixesUseSelectedFormat() {
        assertEquals("XGif_1_42.gif",OutputPolicy.name("  ","XGif_1_42.gif",false))
        assertEquals("片段 1.2.mp4",OutputPolicy.name(" 片段 1.2.GIF.mp4 ","default",true))
        assertEquals("夜景 🌌.gif",OutputPolicy.name("夜景 🌌.MP4","default",false))
    }
    @Test fun rejectsPathsAndInvisibleControlCharacters() {
        for(bad in listOf("../out","..","\\export","con.gif","...gif",".mp4","a:b","bad\nfile","\u202etxt","a\u0000b")){
            assertTrue(bad,runCatching{OutputPolicy.name(bad,"default",false)}.isFailure)
        }
    }
    @Test fun byteLimitProtectsLongMultibyteNames() {
        val name="鏡".repeat(73)
        assertEquals("$name.gif",OutputPolicy.name(name,"default",false))
        assertTrue(runCatching{OutputPolicy.name(name+"子","default",false)}.isFailure)
    }
    @Test fun collisionsIgnoreCaseAndKeepUserDots() {
        val names=listOf("v.2.GIF","V.2 (1).gif","v.2 (3).gif","v.2 (2).mp4")
        assertEquals("v.2 (2).gif",OutputPolicy.available("v.2.gif",names))
        assertEquals("v.2.mp4",OutputPolicy.available("v.2.mp4",names))
    }
    @Test fun historyRetainsNewestDistinctUrisAndNotJustNames() {
        fun item(i:Int)=SavedOutput("content://videos/$i","同名.gif","image/gif",100L,i.toLong())
        val history=(1..105).fold(emptyList<SavedOutput>()){ saved,i->OutputPolicy.add(saved,item(i)) }
        assertEquals(100,history.size)
        assertEquals(item(6),history.last())
        val updated=item(8).copy(time=106)
        val next=OutputPolicy.add(history,updated)
        assertEquals(updated,next.first())
        assertEquals(item(105),next[1])
        assertEquals(1,next.count { it.uri==updated.uri })
        assertEquals(100,next.size)
    }
}
