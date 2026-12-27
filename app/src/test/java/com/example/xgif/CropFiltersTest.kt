package com.example.xgif

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CropFiltersTest {
    @get:Rule val temp = TemporaryFolder()
    private val ff = File(System.getenv("XGIF_TEST_FFMPEG") ?: "/usr/bin/ffmpeg")

    private fun run(input: ByteArray, vararg args: String): ByteArray {
        assumeTrue(ff.canExecute())
        val log = File(temp.root, "ffmpeg.log")
        val process = ProcessBuilder(ff.path, "-nostdin", "-loglevel", "error",
            "-f", "rawvideo", "-s", "8x6", *args)
            .redirectError(log).start()
        process.outputStream.use { it.write(input) }
        val bytes = process.inputStream.use { it.readBytes() }
        assertEquals(log.readText(), 0, process.waitFor())
        return bytes
    }

    // Each luma sample identifies a unique original pixel, in row-major order.
    private fun rendered(box: CropBox, width: Int, height: Int): List<Int> {
        val source = ByteArray(48) { (16 + it).toByte() } + ByteArray(24) { 128.toByte() }
        val bytes = run(source, "-pix_fmt", "yuv420p", "-i", "-", "-filter_threads", "1",
            "-vf", box.filter() + "null", "-pix_fmt", "yuv420p", "-f", "rawvideo", "-")
        assertEquals(width * height * 3 / 2, bytes.size)
        return bytes.take(width * height).map { it.toInt() - 16 }
    }

    @Test fun quarterTurnsOnNonSquareVideo() {
        assertEquals(listOf(40,32,24,16,8,0,41), rendered(CropBox(turns=1),6,8).take(7))
        assertEquals((47 downTo 0).toList(), rendered(CropBox(turns=2),8,6))
        assertEquals(listOf(7,15,23,31,39,47,6), rendered(CropBox(turns=3),6,8).take(7))
    }

    @Test fun mirrorsAreInDisplaySpace() {
        assertEquals(listOf(0,8,16,24,32,40), rendered(CropBox(turns=1,flipX=true),6,8).take(6))
        assertEquals(listOf(47,39,31,23,15,7), rendered(CropBox(turns=1,flipY=true),6,8).take(6))
        assertEquals(rendered(CropBox(turns=2),8,6), rendered(CropBox(flipX=true,flipY=true),8,6))
    }

    @Test fun oddOffsetsAreNotRoundedAwayOnSubsampledVideo() {
        val box = CropBox(0f,1f/6,.5f,1f/3)
        assertEquals(listOf(8,9,10,11,16,17,18,19), rendered(box,4,2))
        assertEquals(listOf(9,10,11,12,17,18,19,20), rendered(box.copy(x=1f/8),4,2))
        assertEquals(listOf(38,39,46,47), rendered(CropBox(.99f,.99f,.01f,.01f),2,2))
    }

    @Test fun actualGifCropsAfterRotationAndFlip() {
        val clip = File(temp.root, "input.mkv")
        run(ByteArray(48 * 10) { (16 + 4 * (it % 48)).toByte() },
            "-pix_fmt", "gray", "-i", "-", "-c:v", "ffv1", clip.path)
        val box = CropBox(1f/6,1f/8,.5f,.5f,turns=1,flipX=true)
        val plan = GifPlan(GifQuality(320,256,2),25,0,0,false,0L)
        val out = runBlocking { GifRender(ff,"",temp.root) {}.render(clip,0,400,box,plan,false) }
        val header=ByteArray(10)
        java.io.DataInputStream(out.file.inputStream()).use { it.readFully(header) }
        assertEquals(listOf(4,0,4,0), header.drop(6).map { it.toInt() })
        val decode=ProcessBuilder(ff.path,"-nostdin","-loglevel","error","-i",out.file.path,
            "-frames:v","1","-threads","1","-pix_fmt","rgb24","-f","rawvideo","-")
            .redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val rgb=decode.inputStream.use { it.readBytes() }
        assertEquals(0,decode.waitFor())
        assertEquals(48,rgb.size)
        val pixels=(0..15).map { rgb[it*3].toInt() and 255 }
        assertEquals(listOf(9,17,25,33,10,18,26,34,11,19,27,35,12,20,28,36)
            .map { 16 + it * 4 }, pixels)
    }
}
