package com.example.xgif

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlin.math.*

class Frames(private val a: ComponentActivity, val strip: Filmstrip, val image: ImageView,
             private val hint: TextView) {
    private var work: Job? = null
    private var requests = Channel<Int>(Channel.CONFLATED)
    private var target = 0
    private var exact = -1
    private var duration = 0
    private var current: Bitmap? = null
    fun reset() {
        work?.cancel()
        requests.close()
        requests = Channel(Channel.CONFLATED)
        strip.frames.fill(null)
        strip.invalidate()
        current = null
        exact = -1
        target = 0
        duration = 0
        image.setImageDrawable(null)
        hint.text = ""
    }

    fun seek(ms: Int) {
        if (duration <= 0) return
        target = ms.coerceIn(0,duration-1)
        image.visibility = View.VISIBLE
        if (exact == target) return
        val near = strip.frames.indices.filter { strip.frames[it] != null }
            .minByOrNull { abs(position(it)-target) }
        if (near != null) {
            image.setImageBitmap(strip.frames[near])
            exact = -1
        }
        requests.trySend(target)
    }
    private fun position(i: Int) = (duration-1)*i/strip.frames.lastIndex

    fun load(source: Quality?, total: Int, initial: Int, local: java.io.File?, failed: () -> Unit) {
        reset()
        val url = local?.absolutePath ?: source?.preview ?: return
        if (total <= 0) return
        duration = total
        target = initial.coerceIn(0,total-1)
        hint.text = "正在建立縮圖…"
        val channel = requests
        work = a.lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val reader = MediaMetadataRetriever()
                    try {
                        if (local != null) reader.setDataSource(url) else reader.setDataSource(url,requireNotNull(source).headers)
                        val w = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 640
                        val h = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 360
                        fun frame(t: Int, precise: Boolean, decoder: MediaMetadataRetriever = reader): Bitmap? = runCatching {
                            val edge = if (precise) 540 else 128
                            val mode = if (precise) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                            if (android.os.Build.VERSION.SDK_INT >= 27)
                                decoder.getScaledFrameAtTime(t*1000L,mode,max(2,w*edge/max(w,h)),max(2,h*edge/max(w,h)))
                            else decoder.getFrameAtTime(t*1000L,mode)?.let { raw ->
                                Bitmap.createScaledBitmap(raw,max(2,w*edge/max(w,h)),max(2,h*edge/max(w,h)),true)
                            }
                        }.getOrNull()
                        val slots = listOf(0,4,8,2,6,1,3,5,7)
                        var count = 0
                        suspend fun thumbnail(i: Int, decoder: MediaMetadataRetriever) {
                            ensureActive()
                            val t = (total-1)*i/8
                            val result = frame(t,false,decoder)
                            withContext(Dispatchers.Main) {
                                if (result != null) {
                                    count++
                                    strip.frames[i] = result
                                    strip.invalidate()
                                    if (current == null && (count == 1 || t == target)) image.setImageBitmap(result)
                                }
                                hint.text = "正在建立縮圖  $count / 9"
                            }
                        }
                        val recent = android.util.LruCache<Int,Bitmap>(6)
                        suspend fun render(t: Int) {
                            val result = recent.get(t) ?: frame(t,true)?.also { recent.put(t,it) }
                            withContext(Dispatchers.Main) {
                                if (target == t && result != null) {
                                    exact = t
                                    current = result
                                    image.setImageBitmap(result)
                                }
                            }
                        }
                        suspend fun fill(indices: List<Int>) {
                            for (i in indices) {
                                channel.tryReceive().getOrNull()?.let { render(it) }
                                thumbnail(i,reader)
                            }
                        }
                        if (local == null) fill(slots) else coroutineScope {
                            val other = launch {
                                val second = MediaMetadataRetriever()
                                try {
                                    second.setDataSource(local.absolutePath)
                                    for (i in listOf(4,2,1,5)) thumbnail(i,second)
                                } catch (e: CancellationException) { throw e }
                                catch (_: Exception) { /* retry missing slots below */ }
                                finally { second.release() }
                            }
                            fill(listOf(0,8,6,3,7))
                            other.join()
                            val missing = withContext(Dispatchers.Main) { slots.filter { strip.frames[it] == null } }
                            if (missing.size in 1..8) fill(missing)
                        }
                        withContext(Dispatchers.Main) {
                            if (count == 0) failed()
                            else {
                                hint.text = "拖動綠色把手調整起點和終點"
                                if (exact != target) channel.trySend(target)
                            }
                        }
                        if (count > 0) for (t in channel) render(t)
                    } finally { reader.release() }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { ensureActive(); failed() }
        }
    }
}
