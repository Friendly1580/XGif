package com.example.xgif

import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*

internal data class GifOutput(val file:File,val summary:String)

/** Two passes avoid buffering a long clip's decoded frames while waiting for the palette. */
internal class GifRender(
    private val binary:File,private val libraries:String,private val dir:File,
    private val status:(String)->Unit
) {
    private suspend fun run(args:List<String>){
        currentCoroutineContext().ensureActive()
        val log=File(dir,"render.log")
        val builder=ProcessBuilder(listOf(binary.absolutePath,"-nostdin","-hide_banner","-loglevel","error","-y","-threads","2")+args)
            .directory(dir).redirectErrorStream(true).redirectOutput(log)
        if(libraries.isNotEmpty())builder.environment()["LD_LIBRARY_PATH"]=libraries
        builder.environment()["TMPDIR"]=dir.absolutePath
        val process=builder.start()
        try{
            while(!process.waitFor(200,TimeUnit.MILLISECONDS)){
                currentCoroutineContext().ensureActive()
                check(dir.usableSpace>24L*1024*1024){"暫存空間不足，請縮短片段或降低寬度。"}
            }
            check(process.exitValue()==0){
                val reason=log.bufferedReader().use{it.readLine().orEmpty()}.replace(dir.absolutePath,"").take(180)
                "GIF 編碼失敗：$reason"
            }
        }finally{if(process.isAlive)process.destroyForcibly()}
    }

    suspend fun render(source:File,lo:Int,hi:Int,crop:CropBox?,plan:GifPlan,estimate:Boolean):GifOutput {
        val length=hi-lo
        val input=listOf("-ss",SharedVideo.time(lo),"-t",SharedVideo.time(length),"-i",source.absolutePath)
        val palette=File(dir,"palette.png")
        val forward=File(dir,"frames.gif")
        val result=File(dir,"render.gif")
        var q=plan.quality
        val sample=if(estimate)plan.sample(length) else ""
        for(attempt in 1..6){
            forward.delete();result.delete();palette.delete()
            val prefix=if(estimate)"抽樣估算" else if(plan.limit>0)"容量調整 $attempt/6" else "製作 GIF"
            val filter=plan.filter(q,crop?.filter().orEmpty(),sample)
            status("$prefix · 分析 ${q.colors} 色調色盤…")
            run(input+listOf("-map","0:v:0","-an","-filter_threads","1","-vf",
                "$filter,palettegen=max_colors=${q.colors}:reserve_transparent=0:stats_mode=full",
                "-frames:v","1","-threads","1",palette.absolutePath))
            check(palette.length()>0){"選定時間內沒有可用畫面。"}
            status("$prefix · 編碼中，寬度上限 ${q.width} px…")
            val graph="[0:v:0]$filter,${plan.timing}[v];[v][1:v]paletteuse=dither=${q.dither}[out]"
            run(input+listOf("-i",palette.absolutePath,"-filter_complex_threads","1","-filter_complex",graph,
                "-map","[out]","-an","-fps_mode","passthrough","-enc_time_base","1:100",
                "-gifflags","0","-global_palette","1","-final_delay",plan.delay,"-loop","-1",forward.absolutePath))
            check(forward.length()>32){"片段沒有可用影格，請調整起點或終點。"}
            status("$prefix · 整理影格及循環…")
            val info=GifSequence.write(forward,result,plan.direction,plan.loops,plan.dedup,
                if(plan.fps==0 && sample.isEmpty()) (length+5L)/10 else null)
            forward.delete()
            val bytes=result.length()
            if(estimate){
                val projected=plan.estimate(bytes,length)
                val limit=if(plan.limit==0L)"" else " · 上限 "+GifPlan.mb(plan.limit)
                return GifOutput(result,"估計約 "+GifPlan.mb(projected)+limit+
                    (if(length>3000)"（首、中、尾抽樣）" else "（全段試算）")+"，未計自動縮減。")
            }
            if(plan.limit==0L || bytes<=plan.limit){
                val dimensions=result.inputStream().use{stream->
                    val header=ByteArray(10)
                    java.io.DataInputStream(stream).readFully(header)
                    fun word(i:Int)=(header[i].toInt() and 255)+256*(header[i+1].toInt() and 255)
                    "${word(6)} × ${word(8)}"
                }
                val seconds="%.2f".format(java.util.Locale.US,info.durationCs/100.0)
                val repetition=if(plan.loops==0)"無限循環" else "播放 ${plan.loops} 次"
                val mode=listOf("高畫質","平衡","小容量")[q.mode]
                val adjustment=if(q!=plan.quality)" · 已自動調整" else ""
                return GifOutput(result,"$dimensions · ${info.frames} 幀 · 每輪 $seconds 秒 · $repetition\n"+
                    "${GifPlan.mb(bytes)} · ${q.colors} 色 · $mode$adjustment")
            }
            val next=q.smaller(bytes,plan.limit) ?: break
            q=if(attempt==5) GifQuality(100,32,2) else next
        }
        error("仍超過 ${GifPlan.mb(plan.limit)}，未儲存。請縮短片段或提高上限。")
    }
}
