package com.example.xgif

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.*

/** Only completed copies directly below the dedicated cache folder may be reopened. */
internal object LocalVideo {
    private const val LIMIT = 2L * 1024 * 1024 * 1024
    private const val RESERVE = 128L * 1024 * 1024
    private const val EXPIRED = "匯入的暫存檔已失效，請重新選擇影片。"
    internal class Problem(message:String):IOException(message)
    data class Info(val file:File,val title:String,val ms:Int,val w:Int,val h:Int,val sound:Boolean)

    fun requireFile(cacheDir:File,file:File):File {
        val folder=File(cacheDir,"imports").absoluteFile
        val id=file.name.removeSuffix(".video")
        if(file.name!="$id.video" || runCatching { UUID.fromString(id).toString() }.getOrNull()!=id ||
            file.absoluteFile!=File(folder,id+".video") || file.canonicalFile!=File(File(cacheDir.canonicalFile,"imports"),file.name) ||
            !file.isFile || file.length() !in 1L..LIMIT)throw Problem(EXPIRED)
        return file
    }
    fun newFile(cacheDir:File)=File(File(cacheDir,"imports"),UUID.randomUUID().toString()+".video")

    private fun checkSize(bytes:Long,available:Long) {
        if(bytes>LIMIT)throw Problem("影片大於 2 GiB，請先縮短影片。")
        if(available-RESERVE<bytes)throw Problem("匯入空間不足，請清理快取並預留 128 MiB。")
    }

    /** Do not trust a provider's advertised size, nor its display name as a path. */
    suspend fun copy(input:InputStream,dest:File,size:Long,progress:(Long,Long)->Unit) {
        val dir=requireNotNull(dest.parentFile)
        if(!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory)throw Problem("無法建立匯入資料夾。")
        checkSize(size.coerceAtLeast(0),dir.usableSpace)
        val part=File(dir,dest.name+".part")
        if(dest.exists() || !part.createNewFile())throw Problem("暫存檔衝突，請重新選擇影片。")
        try {
            val buf=ByteArray(128*1024)
            var bytes=0L
            var reported=0L
            var available=dir.usableSpace
            part.outputStream().buffered().use { out ->
                while(true){
                    currentCoroutineContext().ensureActive()
                    val n=input.read(buf)
                    if(n<0)break
                    if(n==0)continue
                    if(bytes+n>LIMIT)throw Problem("影片大於 2 GiB，請先縮短影片。")
                    checkSize(n.toLong(),available)
                    out.write(buf,0,n)
                    bytes+=n
                    available-=n
                    if(bytes-reported>=4L*1024*1024) {
                        progress(bytes,size)
                        available=dir.usableSpace
                        reported=bytes
                    }
                }
            }
            currentCoroutineContext().ensureActive()
            if(bytes==0L || (size>0 && size!=bytes))throw Problem("影片讀取不完整，請重新選擇。")
            if(!part.renameTo(dest))throw Problem("無法完成匯入，請檢查可用空間。")
        } finally { part.delete() }
    }

    suspend fun read(ctx:Context,uri:Uri?,dest:File,progress:(Long,Long)->Unit):Info =
        withContext(Dispatchers.IO) {
            var title="手機影片"
            if(uri!=null){
                if(uri.scheme!="content")throw Problem("請從系統檔案選擇器匯入影片。")
                val resolver=ctx.contentResolver
                var size=-1L
                val fields=arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE)
                try{
                    resolver.query(uri,fields,null,null,null)?.use { c ->
                        if(c.moveToFirst()){
                            c.getColumnIndex(fields[0]).takeIf { it>=0 }?.let { col ->
                                c.getString(col)?.filterNot { it.isISOControl() }?.take(100)
                                    ?.takeIf { it.isNotBlank() }?.let { title=it }
                            }
                            c.getColumnIndex(fields[1]).takeIf { it>=0 && !c.isNull(it) }?.let { size=c.getLong(it) }
                        }
                    }
                }catch(e:CancellationException){throw e}
                catch(_:Exception){ /* Some content providers only support openInputStream. */ }
                ensureActive()
                val input=resolver.openInputStream(uri) ?: throw Problem("無法開啟影片，請重新選擇。")
                input.use { copy(it,dest,size,progress) }
            }
            ensureActive()
            val file=requireFile(ctx.cacheDir,dest)
            val meta=MediaMetadataRetriever()
            try {
                meta.setDataSource(file.absolutePath)
                fun number(key:Int)=meta.extractMetadata(key)?.toLongOrNull() ?: 0L
                val ms=number(MediaMetadataRetriever.METADATA_KEY_DURATION)
                val w=number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
                val h=number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
                if(ms>86400000L)throw Problem("影片長度超過 24 小時，請先縮短影片。")
                if(ms<1 || w<2 || h<2)throw Problem("未能辨識影片或片長，請選擇其他影片。")
                val rotate=number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)%180L!=0L
                val sound=meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)=="yes"
                Info(file,title,ms.toInt(),if(rotate)h else w,if(rotate)w else h,sound)
            }finally { meta.release() }
        }
}
