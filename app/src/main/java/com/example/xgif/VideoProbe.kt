package com.example.xgif

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.ffmpeg.FFmpeg
import org.json.JSONObject
import kotlinx.coroutines.sync.Mutex

val engineLock = Mutex()

data class Quality(val label: String, val id: String, val silent: Boolean, val preview: String?,
                   val headers: Map<String,String>, val height: Int, val avc: Boolean, val width:Int=0) {
    override fun toString() = label
}
data class VideoInfo(val title: String, val duration: Int, val options: List<Quality>, val audio: Quality?, val streams: List<Quality>)

fun probe(context: Context, link: String, index: Int, pid: String): VideoInfo {
    SharedVideo.checkHost(link)
    val engine = YoutubeDL.getInstance()
    engine.init(context)
    FFmpeg.getInstance().init(context)
    val request = YoutubeDLRequest(link)
    request.addOption("--no-config")
    request.addOption("--no-playlist")
    request.addOption("--playlist-items", index.toString())
    request.addOption("--socket-timeout", "12")
    request.addOption("--retries", "1")
    request.addOption("--skip-download")
    request.addOption("-j")
    val json = JSONObject(engine.execute(request, pid, false) { _, _, _ -> }.out
        .lineSequence().first { it.trimStart().startsWith("{") })
    require(!json.optBoolean("is_live"))
    val list = json.optJSONArray("formats") ?: org.json.JSONArray().put(json)
    val audio = (0 until list.length()).mapNotNull { i ->
        val f = list.optJSONObject(i) ?: return@mapNotNull null
        val url = f.optString("url")
        if (f.optString("vcodec") != "none" || f.optString("ext") !in listOf("m4a","mp4") ||
            f.optBoolean("has_drm") || !BiliPreview.allowed(url)) return@mapNotNull null
        val headers = f.optJSONObject("http_headers") ?: json.optJSONObject("http_headers")
        val fields = listOf("User-Agent","Referer","Origin").mapNotNull { key ->
            headers?.optString(key)?.takeIf { it.isNotBlank() }?.let { key to it }
        }.toMap()
        Quality("音訊", f.optString("format_id"), false, url, fields, 0, false)
    }.firstOrNull()
    val streams = (list.length()-1 downTo 0).mapNotNull { i ->
        val f = list.optJSONObject(i) ?: return@mapNotNull null
        val id = f.optString("format_id")
        val height = f.optInt("height")
        val width = f.optInt("width")
        val ext = f.optString("ext")
        if (height <= 0 || f.optString("vcodec") == "none" || f.optBoolean("has_drm") ||
            ext !in listOf("mp4","webm","mov","mkv") || !id.matches(Regex("[a-zA-Z0-9_.-]{1,100}"))) return@mapNotNull null
        val headers = f.optJSONObject("http_headers") ?: json.optJSONObject("http_headers")
        val preview = f.optString("url").takeIf { it.startsWith("https://") && ext == "mp4" &&
            f.optString("protocol") == "https" && !f.has("fragments") }
        val size = if (width > 0) "$width × $height" else "${height}p"
        Quality("$size · ${ext.uppercase()}", id, f.optString("acodec") == "none", preview,
            listOf("User-Agent","Referer","Origin").mapNotNull { key ->
                headers?.optString(key)?.takeIf { it.isNotBlank() }?.let { key to it }
            }.toMap(), height, f.optString("vcodec").startsWith("avc"),width)
    }.sortedByDescending { it.avc }.sortedByDescending { it.label.endsWith("MP4") }
    val options = streams.distinctBy { it.label }
    return VideoInfo(json.optString("title","影片").take(120),
        (json.optDouble("duration",0.0) * 1000).toInt().coerceIn(0,86400000), options, audio, streams.filter { it.preview != null })
}
