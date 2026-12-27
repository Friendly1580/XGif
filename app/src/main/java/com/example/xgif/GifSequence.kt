package com.example.xgif

import java.io.*

/**
 * Index FFmpeg's opaque full-canvas GIF (-gifflags 0 -global_palette 1)
 * and reorder compressed image records on disk. No decoded frame queue.
 */
internal object GifSequence {
    data class Info(val frames: Int, val durationCs: Long)
    private data class Frame(val start: Long, val data: Long, val end: Long,
                             val delay: Int, val palette: ByteArray)

    private fun DataInputStream.word() = readUnsignedByte() or (readUnsignedByte() shl 8)
    private fun OutputStream.word(value: Int) { write(value); write(value ushr 8) }
    private fun DataInputStream.table(flags: Int): ByteArray {
        val size = if (flags and 128 == 0) 0 else 6 shl (flags and 7)
        return ByteArray(size).also { readFully(it) }
    }

    // Count bytes before buffering rather than seeking for every 255-byte sub-block.
    private class Position(input: InputStream) : FilterInputStream(input) {
        var pos = 0L
        override fun read(): Int = super.read().also { if (it >= 0) pos++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int =
            super.read(b, off, len).also { if (it > 0) pos += it }
    }

    private fun index(source: File, output: OutputStream): List<Frame> {
        val frames = ArrayList<Frame>()
        val position = Position(source.inputStream().buffered(65536))
        DataInputStream(position).use { input ->
            val header = ByteArray(13)
            input.readFully(header)
            require(String(header, 0, 3, Charsets.US_ASCII) == "GIF")
            val global = input.table(header[10].toInt())
            output.write("GIF89a".toByteArray(Charsets.US_ASCII))
            output.write(header, 6, 7)
            output.write(global)
            val scratch = ByteArray(255)
            fun skipBlocks() {
                while (true) {
                    val n = input.readUnsignedByte()
                    if (n == 0) return
                    input.readFully(scratch, 0, n)
                }
            }
            var delay = 0
            while (true) {
                val start = position.pos
                when (input.readUnsignedByte()) {
                    0x3b -> break
                    0x21 -> if (input.readUnsignedByte() == 0xf9) {
                        require(input.readUnsignedByte() == 4)
                        require(input.readUnsignedByte() and 1 == 0) { "GIF 需使用不透明影格" }
                        delay = input.word()
                        input.readUnsignedByte()
                        require(input.readUnsignedByte() == 0)
                    } else skipBlocks()
                    0x2c -> {
                        require(frames.size < 65536)
                        require(input.word() == 0 && input.word() == 0)
                        for (i in 6..9) require(input.readByte() == header[i]) { "GIF 需使用完整影格" }
                        val flags = input.readUnsignedByte()
                        require(flags and 64 == 0)
                        val local = input.table(flags)
                        val palette = if (local.isEmpty() || local.contentEquals(global)) global else local
                        val data = position.pos
                        input.readUnsignedByte() // LZW minimum code size
                        skipBlocks()
                        frames.add(Frame(start, data, position.pos, delay, palette))
                        delay = 0
                    }
                    else -> error("GIF 影格格式錯誤")
                }
            }
        }
        require(frames.isNotEmpty()) { "GIF 沒有可用影格" }
        return frames
    }

    fun write(source: File, dest: File, direction: Int, loops: Int, dedup: Boolean, targetCs: Long? = null): Info {
        require(direction in 0..2 && loops in 0..65535 && source.canonicalFile != dest.canonicalFile)
        val buf = ByteArray(65536)
        val cmp = ByteArray(buf.size)
        var count = 0
        var duration = 0L
        dest.outputStream().buffered(65536).use { output ->
            val frames = index(source, output).toMutableList()
            // At a clip boundary the GIF muxer may encode the final frame as just 10 ms.
            // Correct the forward duration before changing the playback order.
            if (targetCs != null) {
                val last = frames.last()
                val tail = targetCs - frames.sumOf { it.delay.toLong() } + last.delay
                frames[frames.lastIndex] = last.copy(delay = tail.coerceIn(1L,65535L).toInt())
            }
            if (loops != 1) {
                output.write(byteArrayOf(0x21, 0xff.toByte(), 11))
                output.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
                output.write(3); output.write(1)
                output.word(if (loops == 0) 0 else loops - 1)
                output.write(0)
            }
            RandomAccessFile(source, "r").use { input ->
                // FFmpeg's LZW is deterministic for this single-palette encoder.
                // Ignore timing extensions; compare the exact compressed pixels.
                fun same(a: Frame, b: Frame): Boolean {
                    val length = a.end - a.data
                    if (length != b.end - b.data || !a.palette.contentEquals(b.palette)) return false
                    var offset = 0L
                    while (offset < length) {
                        val n = minOf(length - offset, buf.size.toLong()).toInt()
                        input.seek(a.data + offset); input.readFully(buf, 0, n)
                        input.seek(b.data + offset); input.readFully(cmp, 0, n)
                        for (i in 0 until n) if (buf[i] != cmp[i]) return false
                        offset += n
                    }
                    return true
                }
                fun emit(frame: Frame, delay: Int) {
                    output.write(byteArrayOf(0x21, 0xf9.toByte(), 4, 4))
                    output.word(delay); output.word(0)
                    input.seek(frame.start)
                    var remaining = frame.end - frame.start
                    while (remaining > 0) {
                        val n = minOf(remaining, buf.size.toLong()).toInt()
                        input.readFully(buf, 0, n); output.write(buf, 0, n)
                        remaining -= n
                    }
                    count++
                    duration += delay
                }
                var pending: Frame? = null
                var hold = 0
                fun add(frame: Frame) {
                    val last = pending
                    if (last != null && (!dedup || hold + frame.delay > 65535 || !same(last, frame))) {
                        emit(last, hold)
                        hold = 0
                    }
                    pending = frame
                    hold += frame.delay
                }
                if (direction == 1) frames.asReversed().forEach(::add)
                else {
                    frames.forEach(::add)
                    if (direction == 2) for (i in frames.lastIndex - 1 downTo 1) add(frames[i])
                }
                emit(requireNotNull(pending), hold)
                output.write(0x3b)
            }
        }
        return Info(count, duration)
    }
}
