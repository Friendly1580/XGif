package com.example.xgif

import android.content.Context
import android.media.MediaMetadataRetriever
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock

class PreviewCache(private val context: Context) {
    private val dir = File(context.cacheDir,"preview-" + UUID.randomUUID())
    private val id = UUID.randomUUID().toString()
    @Volatile private var closed = false

    fun close() {
        closed = true
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
            dir.deleteRecursively()
        }
    }

    suspend fun fetch(link: String, index: Int, report: (Int)->Unit): File =
        withContext(Dispatchers.IO) {
            engineLock.withLock {
                ensureActive()
                check(!closed)
                context.cacheDir.listFiles()?.filter { it.name.startsWith("preview-") &&
                    it.lastModified() < System.currentTimeMillis()-86400000L }?.forEach { it.deleteRecursively() }
                check(dir.mkdirs() && dir.usableSpace > 220L*1024*1024) { "預覽需預留 220 MB 空間" }
                val request = YoutubeDLRequest(link)
                request.addOption("--no-config")
                request.addOption("--no-playlist")
                request.addOption("--playlist-items",index.toString())
                request.addOption("--socket-timeout","12")
                request.addOption("--retries","1")
                request.addOption("--fragment-retries","1")
                request.addOption("--max-filesize","160M")
                request.addOption("-f","b[ext=mp4][height<=360][vcodec^=avc]/bv[ext=mp4][height<=360][vcodec^=avc]+ba[ext=m4a]/wv*[ext=mp4][vcodec^=avc]/wv*[ext=mp4]/wv*")
                request.addOption("--merge-output-format","mp4")
                request.addOption("--recode-video","mp4")
                val file = File(dir,"preview.mp4")
                request.addOption("-o",File(dir,"preview.%(ext)s").absolutePath)
                try {
                    YoutubeDL.getInstance().execute(request,id,false) { percent,_,_ ->
                        if (percent >= 0 && !closed) report(percent.toInt().coerceIn(0,100))
                    }
                    ensureActive()
                    check(!closed && file.length() in 32L..167772160L)
                    val reader = MediaMetadataRetriever()
                    try {
                        reader.setDataSource(file.absolutePath)
                        check(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes")
                    } finally { reader.release() }
                    file
                } finally { if (closed) dir.deleteRecursively() }
            }
        }
}
