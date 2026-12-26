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

    suspend fun fetch(link: String, index: Int, options: List<Quality>, audio: Quality?, onVideo: (File)->Unit, report: (Int)->Unit): File =
        withContext(Dispatchers.IO) {
            engineLock.withLock {
                ensureActive()
                check(!closed)
                context.cacheDir.listFiles()?.filter { it.name.startsWith("preview-") &&
                    it.lastModified() < System.currentTimeMillis()-86400000L }?.forEach { it.deleteRecursively() }
                check(dir.mkdirs() && dir.usableSpace > 390L*1024*1024) { "預覽需預留 390 MB 空間" }
                val file = File(dir,"preview.mp4")
                fun validate(file: File) {
                    check(file.length() in 32L..167772160L) { "empty" }
                    val reader = MediaMetadataRetriever()
                    try {
                        reader.setDataSource(file.absolutePath)
                        check(reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes")
                        check(reader.getFrameAtTime(0L,MediaMetadataRetriever.OPTION_CLOSEST_SYNC) != null)
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { error("decode") }
                    finally { reader.release() }
                }
                fun reason(e: Exception): String {
                    val msg = e.message.orEmpty()
                    return when {
                        "160 MB" in msg || "max-filesize" in msg -> "超過 160 MB"
                        "decode" in msg -> "手機無法解碼"
                        "empty" in msg -> "未取得影片或超出大小限制"
                        "format" in msg -> "無相容畫質"
                        e is java.net.SocketTimeoutException -> "連線逾時"
                        else -> Regex("HTTP(?: Error)? [0-9]{3}").find(msg)?.value ?: "下載中斷"
                    }
                }
                val reasons = linkedSetOf<String>()
                val backup = File(dir,"picture.mp4")
                val merged = File(dir,"combined.mp4")
                val audioFile = File(dir,"track.m4a")
                val sound = audio?.let { stream ->
                    async(Dispatchers.IO) {
                        try {
                            BiliPreview.save(stream,audioFile) {}
                            audioFile
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { null }
                    }
                }
                val direct = try {
                    tryPreviews(BiliPreview.candidates(options), file, backup, merged,
                        active = { !closed },
                        download = { candidate ->
                            BiliPreview.save(candidate,file,report)
                            ensureActive()
                            validate(file)
                            PreviewAudio.hasAudio(file)
                        },
                        onVideo = { withContext(Dispatchers.Main) { onVideo(backup) } },
                        combine = { video ->
                            report(-1)
                            val track = sound?.await()
                            if (track == null) false else {
                                check(dir.usableSpace > video.length() + track.length())
                                PreviewAudio.combine(video,track,merged)
                                validate(merged)
                                true
                            }
                        },
                        hasSound = { !it.silent },
                        failed = { e, merging ->
                            reasons.add(if (merging) "音軌合併失敗" else reason(e))
                        })
                } finally {
                    sound?.cancelAndJoin()
                    audioFile.delete()
                }
                ensureActive()
                PreviewFallback.requireActive(!closed)
                if (direct != null) return@withLock direct
                val request = YoutubeDLRequest(link)
                request.addOption("--no-config")
                request.addOption("--no-playlist")
                request.addOption("--playlist-items",index.toString())
                request.addOption("--socket-timeout","12")
                request.addOption("--retries","1")
                request.addOption("--fragment-retries","1")
                request.addOption("--max-filesize","160M")
                request.addOption("-f","w[ext=mp4][vcodec^=avc]/wv[ext=mp4][vcodec^=avc]+ba[ext=m4a]/w[ext=mp4]/wv[ext=mp4]+ba/wv*+ba/wv*")
                request.addOption("--merge-output-format","mp4")
                request.addOption("--recode-video","mp4")
                request.addOption("-o",File(dir,"preview.%(ext)s").absolutePath)
                try {
                    PreviewFallback.requireActive(isActive && !closed)
                    YoutubeDL.getInstance().execute(request,id,false) { percent,_,_ ->
                        if (percent >= 0 && !closed) report(percent.toInt().coerceIn(0,100))
                    }
                    ensureActive()
                    PreviewFallback.requireActive(!closed)
                    validate(file)
                    if (backup.exists() && !PreviewAudio.hasAudio(file)) {
                        file.delete()
                        backup
                    } else file
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    PreviewFallback.checkFailure(e, isActive && !closed)
                    file.delete()
                    if (backup.exists()) return@withLock backup
                    reasons.add(reason(e))
                    error("預覽失敗：" + reasons.joinToString("、"))
                } finally { if (closed) dir.deleteRecursively() }
            }
        }
}

/** Preserve the first decodable silent file: Frames may already be reading it. */
internal suspend fun <T : Any> tryPreviews(
    candidates: List<T>, file: File, backup: File, merged: File,
    active: () -> Boolean,
    download: suspend (T) -> Boolean,
    onVideo: suspend () -> Unit,
    combine: suspend (File) -> Boolean,
    failed: (Exception, Boolean) -> Unit,
    hasSound: (T) -> Boolean
): File? {
    val plan = PreviewFallback<T>(candidates) { hasSound(it) }
    val job = currentCoroutineContext().job
    fun running() = job.isActive && active()
    while (true) {
        val candidate = plan.next(running()) ?: return null
        var merging = false
        var result: File? = null
        try {
            val audible = download(candidate)
            PreviewFallback.requireActive(running())
            if (audible) {
                result = file
                return file
            }
            val video = if (!plan.hasBackup()) {
                check(file.renameTo(backup))
                plan.rememberSilent()
                onVideo()
                backup
            } else file
            PreviewFallback.requireActive(running())
            merging = true
            val ok = combine(video)
            PreviewFallback.requireActive(running())
            if (ok) {
                result = merged
                return merged
            }
        } catch (e: Exception) {
            PreviewFallback.checkFailure(e, running())
            failed(e, merging)
        } finally {
            if (result != file) file.delete()
            if (result != merged) merged.delete()
        }
    }
}
