package com.example.xgif

import java.io.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GifSequenceTest {
    @get:Rule val temp = TemporaryFolder()
    private val palette = byteArrayOf(0,0,0, -1,0,0, 0,-1,0, 0,0,-1)
    private fun make(vararg frames: Pair<Int,Int>, firstLocal:Boolean = false):File {
        val file = temp.newFile()
        file.outputStream().use { out ->
            out.write("GIF89a".toByteArray())
            out.write(byteArrayOf(1,0,1,0,0x81.toByte(),0,0))
            out.write(palette)
            frames.forEachIndexed { i,(id,delay) ->
                out.write(byteArrayOf(33,-7,4,4,delay.toByte(),(delay shr 8).toByte(),0,0))
                out.write(byteArrayOf(44,0,0,0,0,1,0,1,0))
                if (i == 0 && firstLocal) { out.write(129); out.write(palette) } else out.write(0)
                // 3-bit LZW: clear, one palette index, end
                out.write(byteArrayOf(2,2,(0x44 + 8*id).toByte(),1,0))
            }
            out.write(59)
        }
        return file
    }

    private fun checkOutput(file:File, loops:Int, vararg frames: Pair<Int,Int>) {
        val raw = file.readBytes().map { it.toInt() and 255 }
        var p = 25
        if (loops != 1) {
            assertEquals("NETSCAPE2.0", String(file.readBytes(), p + 3, 11))
            assertEquals((loops-1).coerceAtLeast(0), raw[p+16] + raw[p+17]*256)
            p += 19
        }
        for ((id,delay) in frames) {
            assertEquals(33,raw[p])
            assertEquals(delay,raw[p+4]+256*raw[p+5])
            assertEquals(44,raw[p+8])
            p += if (raw[p+17] == 129) 30 else 18
            assertEquals(id, (raw[p+2] shr 3) and 3)
            p += 5
        }
        assertEquals(59,raw[p])
        assertEquals(p+1,raw.size)
    }

    @Test fun shortFinalDelayCorrectedBeforeReverse(){
        val out=temp.newFile()
        val info=GifSequence.write(make(1 to 4,2 to 5,3 to 1),out,1,1,true,13L)
        assertEquals(13L,info.durationCs)
        checkOutput(out,1,3 to 4,2 to 5,1 to 4)
    }

    @Test fun reverseKeepsFrameDelays() {
        val out = temp.newFile()
        val info = GifSequence.write(make(0 to 3, 1 to 5, 2 to 2),out,1,1,false)
        assertEquals(10L,info.durationCs)
        checkOutput(out,1,2 to 2,1 to 5,0 to 3)
    }
    @Test fun pingPongHasNoDuplicateEndpoints() {
        val out = temp.newFile()
        val info = GifSequence.write(make(0 to 4, 1 to 5, 2 to 2),out,2,0,false)
        assertEquals(4,info.frames)
        checkOutput(out,0,0 to 4,1 to 5,2 to 2,1 to 5)
    }
    @Test fun mergePreservesTimeAndOrder() {
        val out = temp.newFile()
        val source = make(1 to 5,1 to 6,2 to 7,1 to 9,firstLocal=true)
        val info = GifSequence.write(source,out,0,300,true)
        assertEquals(27L,info.durationCs)
        checkOutput(out,300,1 to 11,2 to 7,1 to 9)
    }
    @Test fun disableDedupAndSplitOverflow(){
        val source = make(1 to 65530,1 to 8,1 to 4)
        val out = temp.newFile()
        GifSequence.write(source,out,0,1,false)
        checkOutput(out,1,1 to 65530,1 to 8,1 to 4)
        GifSequence.write(source,out,0,1,true)
        checkOutput(out,1,1 to 65530,1 to 12)
    }
    @Test fun shortPingPong(){
        val out = temp.newFile()
        GifSequence.write(make(1 to 8),out,2,3,true)
        checkOutput(out,3,1 to 8)
        GifSequence.write(make(2 to 3,3 to 7),out,2,2,false)
        checkOutput(out,2,2 to 3,3 to 7)
    }
    @Test fun ffmpegOpaqueFixture() {
        // Two independent 32x16 opaque red frames produced by FFmpeg -gifflags 0.
        val file = temp.newFile()
        file.outputStream().use { out ->
            fun bytes(hex:String) = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            out.write(bytes("47494638396120001000f71f31"))
            repeat(256) { out.write(byteArrayOf(-3,0,0)) }
            repeat(2) { out.write(bytes("21f9040404001f002c00000000200010000008270001081c48b0a0c18308132a5cc8b0a1c38710234a9c48b1a2c58b18336adcc8b1a3c78f10030200")) }
            out.write(59)
        }
        assertEquals(GifSequence.Info(1,8L), GifSequence.write(file,temp.newFile(),0,1,true))
    }
}
