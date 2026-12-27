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
    var onSize:(Int,Int)->Unit={_,_->}
    private var work:Job?=null
    private var requests=Channel<Unit>(Channel.CONFLATED)
    private var times=emptyList<Int>()
    private var target=0
    private var duration=0
    private var exact=-1
    private val cache=object:android.util.LruCache<Int,Bitmap>(12*1024*1024){
        override fun sizeOf(key:Int,value:Bitmap)=value.allocationByteCount
    }
    init { strip.request={ refresh() } }
    private fun refresh(){
        if(duration<=0)return
        val next=strip.samples()
        if(next==times)return
        times=next
        strip.frames=Array<Bitmap?>(next.size){cache.get(if(next.size>9)next[it]+100000000 else next[it])}
        strip.invalidate()
        requests.trySend(Unit)
    }
    fun reset(){
        work?.cancel();requests.close()
        requests=Channel(Channel.CONFLATED)
        times=emptyList();duration=0;exact=-1;target=0
        cache.evictAll()
        strip.frames.fill(null);strip.invalidate()
        image.setImageDrawable(null);hint.text=""
    }
    fun seek(ms:Int){
        if(duration<=0)return
        target=ms.coerceIn(0,duration-1)
        image.visibility=View.VISIBLE
        if(exact==target)return
        val hit=cache.get(-1-target)
        if(hit!=null){
            exact=target;image.setImageBitmap(hit)
        }else{
            exact=-1
            times.indices.filter{strip.frames[it]!=null}.minByOrNull{abs(times[it]-target)}
                ?.let{image.setImageBitmap(strip.frames[it])}
        }
        requests.trySend(Unit)
    }
    fun load(source:Quality?,total:Int,initial:Int,local:java.io.File?,failed:()->Unit){
        reset()
        val url=local?.absolutePath ?: source?.preview ?: return
        if(total<=0)return
        duration=total;target=initial.coerceIn(0,total-1)
        hint.text="正在載入選取位置…"
        refresh()
        val queue=requests
        work=a.lifecycleScope.launch {
            val reader=MediaMetadataRetriever()
            try{
                val (w,h)=withContext(Dispatchers.IO){
                    if(local!=null)reader.setDataSource(url) else reader.setDataSource(url,requireNotNull(source).headers)
                    val w=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 640
                    val h=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 360
                    val angle=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    if(angle%180!=0) h to w else w to h
                }
                ensureActive()
                onSize(w,h)
                suspend fun frame(t:Int,large:Boolean,precise:Boolean):Bitmap?=withContext(Dispatchers.IO){
                    val edge=if(large)540 else 144
                    val mode=if(precise)MediaMetadataRetriever.OPTION_CLOSEST else MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                    val width=max(2,w*edge/max(w,h))
                    val height=max(2,h*edge/max(w,h))
                    try {
                        if(android.os.Build.VERSION.SDK_INT>=27)
                            reader.getScaledFrameAtTime(t*1000L,mode,width,height)
                        else reader.getFrameAtTime(t*1000L,mode)?.let{Bitmap.createScaledBitmap(it,width,height,true)}
                    }catch(e:CancellationException){throw e}
                    catch(_:Exception){null}
                }
                var lastAttempt=-1
                var loaded=false
                for(signal in queue){
                    val batch=times
                    val precise=batch.size>9
                    for(t in PreviewPlan.priority(batch,target)){
                        ensureActive()
                        if(times!==batch)break
                        if(exact!=target && lastAttempt!=target){
                            val at=target
                            lastAttempt=at
                            val key=-1-at
                            val pic=cache.get(key) ?: frame(at,true,true)
                            if(pic!=null){
                                loaded=true;cache.put(key,pic)
                                if(at==target){exact=at;image.setImageBitmap(pic)}
                                else {lastAttempt=-1;break}
                            }
                        }
                        if(times!==batch)break
                        val key=if(precise)t+100000000 else t
                        val thumb=cache.get(key) ?: frame(t,false,precise) ?: continue
                        cache.put(key,thumb)
                        if(times!==batch)break
                        loaded=true
                        for(i in batch.indices)if(batch[i]==t)strip.frames[i]=thumb
                        strip.invalidate()
                        if(image.drawable==null)image.setImageBitmap(thumb)
                        val count=strip.frames.count{it!=null}
                        hint.text=if(count==batch.size)"拖動綠色把手調整起點和終點" else "正在建立縮圖  $count / ${batch.size}"
                    }
                    if(!loaded && times===batch && batch.isNotEmpty()){
                        failed();break
                    }
                }
            }catch(e:CancellationException){throw e}
            catch(_:Exception){ensureActive();failed()}
            finally{withContext(NonCancellable+Dispatchers.IO){runCatching{reader.release()}}}
        }
    }
}
