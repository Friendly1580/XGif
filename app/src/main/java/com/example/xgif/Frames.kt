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
                        fun frame(t: Int, precise: Boolean): Bitmap? = runCatching {
                            val edge = if (precise) 640 else 210
                            val mode = if (precise) MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                            if (android.os.Build.VERSION.SDK_INT >= 27)
                                reader.getScaledFrameAtTime(t*1000L,mode,max(2,w*edge/max(w,h)),max(2,h*edge/max(w,h)))
                            else reader.getFrameAtTime(t*1000L,mode)?.let { raw ->
                                Bitmap.createScaledBitmap(raw,max(2,w*edge/max(w,h)),max(2,h*edge/max(w,h)),true)
                            }
                        }.getOrNull()
                        val order = listOf(0,4,8,2,6,1,3,5,7).iterator()
                        var count = 0
                        while (isActive) {
                            val request = channel.tryReceive().getOrNull()
                            if (request != null || !order.hasNext()) {
                                val t = request ?: channel.receiveCatching().getOrNull() ?: break
                                val result = frame(t,true)
                                withContext(Dispatchers.Main) {
                                    if (target == t && result != null) {
                                        exact = t
                                        current = result
                                        image.setImageBitmap(result)
                                    }
                                }
                            } else {
                                val i = order.next()
                                val t = withContext(Dispatchers.Main) { position(i) }
                                val result = frame(t,false)
                                withContext(Dispatchers.Main) {
                                    if (result != null) {
                                        count++
                                        strip.frames[i] = result
                                        strip.invalidate()
                                        if (current == null && (count == 1 || t == target)) image.setImageBitmap(result)
                                        if (count == 1) channel.trySend(target)
                                    }
                                    if (!order.hasNext() && count == 0) { failed(); return@withContext }
                                    hint.text = if (order.hasNext()) "正在建立縮圖  $count / 9"
                                        else if (count == 0) "此來源無法讀取縮圖，可用秒數剪輯。"
                                        else "拖動綠色把手調整起點和終點"
                                }
                            }
                        }
                    } finally { reader.release() }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { ensureActive(); failed() }
        }
    }
}
