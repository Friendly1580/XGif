package com.example.xgif

import android.media.*
import java.io.File
import java.nio.ByteBuffer
import kotlinx.coroutines.*

object PreviewAudio {
    fun hasAudio(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            (0 until extractor.trackCount).any {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            }
        } finally { extractor.release() }
    }

    suspend fun combine(video: File, audio: File, dest: File): File {
        val v = MediaExtractor()
        val a = MediaExtractor()
        try {
            fun select(reader: MediaExtractor, file: File, mime: String): MediaFormat {
                reader.setDataSource(file.absolutePath)
                val i = (0 until reader.trackCount).first {
                    reader.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(mime) == true
                }
                reader.selectTrack(i)
                return reader.getTrackFormat(i)
            }
            val vf = select(v, video, "video/")
            val af = select(a, audio, "audio/")
            val mux = MediaMuxer(dest.absolutePath,MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            try {
                val vi = mux.addTrack(vf)
                val ai = mux.addTrack(af)
                if (vf.containsKey(MediaFormat.KEY_ROTATION)) mux.setOrientationHint(vf.getInteger(MediaFormat.KEY_ROTATION))
                mux.start()
                val buffer = ByteBuffer.allocateDirect(4*1024*1024)
                val info = MediaCodec.BufferInfo()
                while (v.sampleTime >= 0 || a.sampleTime >= 0) {
                    currentCoroutineContext().ensureActive()
                    val useVideo = a.sampleTime < 0 || (v.sampleTime >= 0 && v.sampleTime <= a.sampleTime)
                    val reader = if (useVideo) v else a
                    buffer.clear()
                    val size = reader.readSampleData(buffer,0)
                    check(size >= 0)
                    val flags = if (reader.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                        MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    info.set(0,size,reader.sampleTime,flags)
                    mux.writeSampleData(if (useVideo) vi else ai,buffer,info)
                    reader.advance()
                }
                mux.stop()
            } finally { mux.release() }
            check(hasAudio(dest))
            return dest
        } finally { v.release(); a.release() }
    }
}
