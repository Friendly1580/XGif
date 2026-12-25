package com.example.xgif

import org.junit.Test
import org.junit.Assert.*

class PreviewSourceTest {
    private val selected = Quality("854 × 480 · MP4","video",true,"https://example.org/v",emptyMap(),480,true)
    private val audible = selected.copy(id="mux", silent=false,preview="https://example.org/av")
    private val low = audible.copy(id="low",height=360)

    @Test fun keepsAlternateAudioAtSameSize() {
        assertEquals(audible,PreviewSource.choose(selected,listOf(selected,low,audible)))
        assertEquals(low,PreviewSource.choose(selected,listOf(low,selected)))
        assertEquals("video",selected.id)
    }

    @Test fun onlyVideoNeedsCache() {
        assertTrue(PreviewSource.choose(selected,listOf(selected,audible.copy(preview=null)))!!.silent)
        assertNull(PreviewSource.choose(selected,emptyList()))
        assertEquals(audible,PreviewSource.choose(audible,listOf(low,audible)))
    }
}
