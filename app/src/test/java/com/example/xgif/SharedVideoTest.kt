package com.example.xgif

import org.junit.Assert.*
import org.junit.Test

class SharedVideoTest {
    @Test fun shareText() {
        assertEquals("https://b23.tv/Abc", SharedVideo.normalize("【影片標題】 https://b23.tv/Abc。"))
        assertEquals("https://www.bilibili.com/video/BV1?p=2", SharedVideo.normalize("https://www.bilibili.com/video/BV1?p=2"))
        assertEquals("https://www.instagram.com/reel/ABC/", SharedVideo.normalize("Reel https://www.instagram.com/reel/ABC/"))
        assertEquals("https://x.com/i/status/12345", SharedVideo.normalize("https://x.com/u/status/12345/video/1"))
        for (bad in listOf("file:///tmp/a","http://localhost/a","http://127.0.0.1/a","https://x.com@evil.com/a"))
            assertTrue(runCatching { SharedVideo.normalize(bad) }.isFailure)
    }
    @Test fun clip() {
        assertEquals("0.700",SharedVideo.time(700))
        assertEquals("120.005",SharedVideo.time(120005))
        assertEquals("80",SharedVideo.format("80",true,false))
        assertTrue(SharedVideo.format("80",true,true).startsWith("80+ba"))
    }
}
