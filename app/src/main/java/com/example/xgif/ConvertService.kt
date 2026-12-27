package com.example.xgif

import android.app.*
import android.content.Intent
import android.net.Uri
import android.os.*
import androidx.documentfile.provider.DocumentFile
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.UUID

data class TaskState(val busy: Boolean = false, val message: String = "貼上影片連結，選擇資料夾即可開始。", val result: Uri? = null, val mime: String = "image/gif", val previewId:String?=null, val loops:Int=0)

class ConvertService : Service() {
    companion object {
        val state=MutableStateFlow(TaskState())
        @Volatile private var draft:Draft?=null
        private var download:Download?=null
        fun previewFile(id:String)=draft?.takeIf{it.id==id}?.output?.file?.takeIf{it.isFile}
    }
    private data class SourceKey(val url:String,val index:Int,val format:String?)
    private data class RenderKey(val source:SourceKey,val lo:Int,val hi:Int,val crop:CropBox?,val plan:GifPlan)
    private data class Draft(val id:String,val key:RenderKey,val output:GifOutput)
    private data class Download(val key:SourceKey,val file:File,val time:Long)

    private fun saveMedia(file:File,folder:DocumentFile,index:Int,video:Boolean,summary:String=""){
        val ext=if(video)"mp4" else "gif"
        val mime=if(video)"video/mp4" else "image/gif"
        val filename="XGif_${index}_${System.currentTimeMillis()}.$ext"
        state.value=TaskState(true,"正在保存至選定資料夾…")
        val doc=folder.createFile(mime,filename) ?: error("無法建立 $ext 檔案。")
        try{
            val output=contentResolver.openOutputStream(doc.uri,"w") ?: error("無法開啟保存位置。")
            output.use{out->file.inputStream().use{check(it.copyTo(out)==file.length()){"檔案未完整寫入。"}}}
        }catch(e:Exception){
            runCatching{doc.delete()}
            throw e
        }
        state.value=TaskState(message="已保存：$filename\n"+summary.ifEmpty{GifPlan.mb(file.length())},result=doc.uri,mime=mime)
    }

    private fun folderFor(intent:Intent):DocumentFile {
        val tree=Uri.parse(intent.getStringExtra("tree") ?: error("請先選擇保存資料夾。"))
        val folder=DocumentFile.fromTreeUri(applicationContext,tree)
        check(folder!=null && folder.isDirectory && folder.canWrite()){"無法寫入資料夾，請重新選擇保存位置。"}
        return folder
    }

    private fun showOrSave(d:Draft,intent:Intent){
        if(intent.getStringExtra("gifAction")=="preview"){
            state.value=TaskState(message=d.output.summary,previewId=d.id,loops=d.key.plan.loops)
        }else{
            saveMedia(d.output.file,folderFor(intent),d.key.source.index,false,d.output.summary)
        }
    }

    private fun cleanup(){
        val now=System.currentTimeMillis()
        cacheDir.listFiles()?.forEach{f->
            if(f.name.startsWith("job-")) f.deleteRecursively()
            if(f.name.startsWith("gif-draft-") && (f!=draft?.output?.file || now-f.lastModified()>3600000L)) f.delete()
            if(f.name.startsWith("gif-source-") && (f!=download?.file || now-f.lastModified()>900000L)) f.delete()
        }
    }

    private suspend fun renderGif(intent:Intent,dir:File,key:RenderKey,request:YoutubeDLRequest){
        val estimate=intent.getStringExtra("gifAction")=="estimate"
        val cached=download?.takeIf{it.key==key.source && it.file.isFile && System.currentTimeMillis()-it.time in 0..900000L}
        val input=if(cached!=null) cached.file else {
            SharedVideo.checkHost(key.source.url)
            download?.file?.delete()
            download=null
            state.value=TaskState(true,"正在下載 GIF 來源影片…")
            processId=UUID.randomUUID().toString()
            YoutubeDL.getInstance().execute(request,processId,false){pct,_,_->
                if(pct>=0) state.value=TaskState(true,"正在下載影片：${pct.toInt().coerceIn(0,100)}%")
            }
            processId=null
            val original=dir.listFiles()?.singleOrNull{it.isFile && it.name.startsWith("clip.") && it.extension !in listOf("part","ytdl","temp")}
            check(original!=null && original.length() in 32L..209715200L){"未取得可用影片或超過 200 MB 限制。"}
            val source=File(cacheDir,"gif-source-${UUID.randomUUID()}.${original.extension}")
            check(original.renameTo(source)){"無法暫存影片。"}
            source.setLastModified(System.currentTimeMillis())
            download=Download(key.source,source,System.currentTimeMillis())
            source
        }
        val packages=File(noBackupFilesDir,"youtubedl-android/packages")
        val libs=listOf("python","ffmpeg","aria2c").joinToString(":"){File(packages,"$it/usr/lib").absolutePath}
        val binary=File(applicationInfo.nativeLibraryDir,"libffmpeg.so")
        val renderer=GifRender(binary,libs,dir){state.value=TaskState(true,it)}
        val output=renderer.render(input,key.lo,key.hi,key.crop,key.plan,estimate)
        if(estimate){
            state.value=TaskState(message=output.summary)
            return
        }
        val id=UUID.randomUUID().toString()
        val file=File(cacheDir,"gif-draft-$id.gif")
        check(output.file.renameTo(file)){"無法暫存 GIF。"}
        val next=Draft(id,key,output.copy(file=file))
        draft?.output?.file?.delete()
        draft=next
        showOrSave(next,intent)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var processId: String? = null
    private var wake: PowerManager.WakeLock? = null
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) { stopSelf(); return START_NOT_STICKY }
        if (state.value.busy) return START_NOT_STICKY
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("conversion", "影片下載與 GIF 轉換", NotificationManager.IMPORTANCE_LOW))
        val pending = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        startForeground(1, Notification.Builder(this, "conversion")
            .setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("XGIF")
            .setContentText("正在處理，完成後請回到 App 查看結果。")
            .setContentIntent(pending).setOngoing(true).build())
        state.value = TaskState(true, "正在初始化引擎…")
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "xgif:convert").apply { acquire(30 * 60 * 1000L) }
        scope.launch {
            val dir = File(cacheDir, "job-${UUID.randomUUID()}")
            try {
                cleanup()
                if(intent.getStringExtra("gifAction")=="save"){
                    val d=draft
                    check(d!=null && d.id==intent.getStringExtra("previewId") && d.output.file.isFile){"預覽已過期，請重新產生 GIF。"}
                    showOrSave(d,intent)
                    return@launch
                }
                check(dir.mkdirs()) { "無法建立暫存目錄。" }
                engineLock.lock()
                try {
                YoutubeDL.getInstance().init(applicationContext)
                FFmpeg.getInstance().init(applicationContext)
                // 轉換前嘗試更新；更新失敗時，繼續使用現有引擎。
if (!intent.getBooleanExtra("update", false) && (intent.getBooleanExtra("videoOnly",false) || download==null)) {
    state.value = TaskState(
        true,
        "正在檢查並更新 yt-dlp 引擎…"
    )

    try {
        val updateResult = YoutubeDL.getInstance().updateYoutubeDL(
            applicationContext,
            YoutubeDL.UpdateChannel.STABLE
        )

        check(updateResult != null) {
            "引擎更新未完成"
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        // 保留正常的工作取消行為。
        throw e
    } catch (e: Exception) {
        state.value = TaskState(
            true,
            "引擎更新失敗，繼續使用現有版本處理…"
        )
    }
}
                if (intent.getBooleanExtra("update", false)) {
                    state.value = TaskState(true, "正在更新擷取引擎…")
                    YoutubeDL.getInstance().updateYoutubeDL(applicationContext)
                    state.value = TaskState(message = "擷取引擎已更新，可以再次嘗試轉換。")
                } else {
                    val url = SharedVideo.normalize(intent.getStringExtra("url").orEmpty())
                    if(intent.getBooleanExtra("videoOnly",false)) SharedVideo.checkHost(url)
                    val index = intent.getIntExtra("index", 1).also { require(it in 1..4) }
                    val request = YoutubeDLRequest(url)
                    request.addOption("--no-config")
                    request.addOption("--no-playlist")
                    request.addOption("--playlist-items", index.toString())
                    request.addOption("--socket-timeout", "20")
                    request.addOption("--retries", "3")
                    request.addOption("--fragment-retries", "3")
                    request.addOption("-o", File(dir, "clip.%(ext)s").absolutePath)
                    val videoOnly = intent.getBooleanExtra("videoOnly", false)
                    val crop = CropBox.read(intent.getFloatArrayExtra("cropBox"))
                    val trim = intent.getBooleanExtra("trim", false)
                    val lo = intent.getIntExtra("startMs", 0)
                    val hi = intent.getIntExtra("endMs", 10000)
                    require(lo >= 0 && hi in (lo+1)..86400000 && (videoOnly || hi-lo <= 60000))
                    val start = SharedVideo.time(lo)
                    val chosen = intent.getStringExtra("formatId")?.let {
                        SharedVideo.format(it, intent.getBooleanExtra("silent",false), videoOnly)
                    }
                    if (videoOnly) {
                        request.addOption("-f", chosen ?: "b[ext=mp4][protocol=https]/bv[ext=mp4]+ba[ext=m4a]/b[ext=mp4]/bv[ext=mp4]/bv*+ba/b")
                        if (trim) {
                            request.addOption("--download-sections", "*$start-" + SharedVideo.time(hi))
                            request.addOption("--force-keyframes-at-cuts")
                        }
                        request.addOption("--recode-video", "mp4")
                        request.addOption("--merge-output-format", "mp4")
                        request.addOption("--abort-on-unavailable-fragments")
                    } else {
                        val plan=GifPlan(GifQuality(intent.getIntExtra("width",480),intent.getIntExtra("colors",256),
                            intent.getIntExtra("quality",0)),intent.getIntExtra("fps",24),
                            intent.getIntExtra("direction",0),intent.getIntExtra("loops",0),
                            intent.getBooleanExtra("dedup",true),intent.getLongExtra("limit",0))
                        val key=RenderKey(SourceKey(url,index,chosen),lo,hi,crop,plan)
                        val previous=draft
                        if(previous!=null && previous.key==key && previous.output.file.isFile && intent.getStringExtra("gifAction")!="estimate"){
                            showOrSave(previous,intent)
                        }else{
                            request.addOption("--max-filesize","200M")
                            request.addOption("-f",chosen ?: "bv*[ext=mp4]/bv*")
                            request.addOption("--abort-on-unavailable-fragments")
                            renderGif(intent,dir,key,request)
                        }
                        return@launch
                    }
                    val folder=folderFor(intent)
                    state.value=TaskState(true,"正在解析及下載第 $index 段影片…")
                    processId=UUID.randomUUID().toString()
                    YoutubeDL.getInstance().execute(request,processId,false){pct,_,_->
                        state.value=TaskState(true,when{
                            pct>=100->"正在整理 MP4 影片…"
                            pct>=0->"正在下載影片：${pct.toInt().coerceIn(0,100)}%"
                            else->"正在解析影片…"
                        })
                    }
                    val original=File(dir,"clip.mp4")
                    val media=if(trim && crop!=null && original.isFile){
                        state.value=TaskState(true,"正在裁切 MP4 畫面…")
                        cropClip(applicationContext,original,crop)
                    }else original
                    check(media.isFile && media.length()>32){"沒有取得完整 MP4，請確認影片序號及貼文內容。"}
                    val header=ByteArray(12)
                    java.io.DataInputStream(media.inputStream()).use{it.readFully(header)}
                    check(String(header,4,4,Charsets.US_ASCII)=="ftyp"){"下載結果不是有效的 MP4。"}
                    saveMedia(media,folder,index,true)
                }
                } finally { engineLock.unlock() }
            } catch (e: Exception) {
                state.value = TaskState(message = "處理失敗：${e.message?.take(1200) ?: "未知錯誤"}\n\n請確認網絡、剩餘空間、貼文是否公開且含有影片。若平台更新了介面，可按「更新擷取引擎」後重試。需要登入的貼文不支援。")
            } finally {
                dir.deleteRecursively()
                processId = null
                wake?.let { if (it.isHeld) it.release() }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }
    override fun onDestroy() {
        processId?.let { runCatching { YoutubeDL.getInstance().destroyProcessById(it) } }
        scope.cancel()
        wake?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }
}
