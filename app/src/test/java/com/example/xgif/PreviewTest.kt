package com.example.xgif
import org.junit.Test
import org.junit.Assert.*

class PreviewTest {
    @Test fun preferCompatibleAndSmall() {
        fun q(height: Int, avc: Boolean) = Quality("video","$height",true,
            "https://media.bilivideo.com/$height",emptyMap(),height,avc)
        val list = listOf(q(480,true),q(240,false),q(360,true))
        assertEquals(listOf(360,480,240),BiliPreview.candidates(list).map { it.height })
        assertEquals("https://b23.tv/AdEfAgk", SharedVideo.normalize("分享 https://b23.tv/AdEfAgk"))
        assertFalse(BiliPreview.allowed("https://media.bilivideo.com.example.org/clip"))
        assertFalse(BiliPreview.allowed("http://media.bilivideo.com/clip"))
    }
}
