package com.example.xgif

import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import kotlinx.coroutines.*

internal suspend fun frameStep(file:File?,stream:Quality?,at:Int,forward:Boolean,total:Int):Int? =
    withContext(Dispatchers.IO){
        val reader=MediaExtractor()
        try{
            if(file!=null)reader.setDataSource(file.absolutePath)
            else {
                val q=requireNotNull(stream)
                reader.setDataSource(requireNotNull(q.preview),q.headers)
            }
            val index=(0 until reader.trackCount).first{
                reader.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/")==true
            }
            reader.selectTrack(index)
            val target=at*1000L
            reader.seekTo((target-1000L).coerceAtLeast(0),MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val points=mutableListOf(0,total)
            var beyond=0
            while(reader.sampleTime>=0){
                ensureActive()
                val t=reader.sampleTime
                val ms=(t/1000L).toInt()
                if(ms in 0..total)points.add(ms)
                // Decode order can differ from presentation order for B frames.
                if(t>target && ++beyond>=32)break
                if(!reader.advance())break
            }
            Timeline.adjacent(points,at,forward)
        }finally{reader.release()}
    }
