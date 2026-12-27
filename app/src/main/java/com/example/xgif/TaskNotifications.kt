package com.example.xgif

import android.app.*
import android.content.Intent
import android.os.SystemClock

internal class TaskNotifications(private val service:Service) {
    private val manager=service.getSystemService(NotificationManager::class.java)
    private val pending=PendingIntent.getActivity(service,0,
        Intent(service,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private var previous=""
    private var last=0L
    private fun notification(text:String,ongoing:Boolean):Notification {
        val percent=if(ongoing)TaskTools.progress(text) else null
        val title=when {
            ongoing->"XGIF · 處理中"
            text.startsWith("處理失敗")->"XGIF · 處理失敗"
            else->"XGIF · 已完成"
        }
        return Notification.Builder(service,if(ongoing)"conversion" else "results")
            .setSmallIcon(if(ongoing)android.R.drawable.stat_sys_download else android.R.drawable.stat_sys_download_done)
            .setContentTitle(title).setContentText(text).setContentIntent(pending)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setOnlyAlertOnce(true)
            .setOngoing(ongoing).setAutoCancel(!ongoing).apply {
                if(ongoing)setProgress(100,percent ?: 0,percent==null)
            }.build()
    }
    fun start(){
        manager.createNotificationChannel(NotificationChannel("conversion","影片下載與 GIF 轉換",NotificationManager.IMPORTANCE_LOW))
        manager.createNotificationChannel(NotificationChannel("results","轉換結果",NotificationManager.IMPORTANCE_DEFAULT))
        manager.cancel(2)
        service.startForeground(1,notification("正在準備…",true))
    }
    @Synchronized fun update(message:String){
        val now=SystemClock.elapsedRealtime()
        if(previous==message || now-last<650 && TaskTools.progress(message)!=null)return
        previous=message;last=now
        runCatching { manager.notify(1,notification(message,true)) }
    }
    fun finish(result:TaskState){
        service.stopForeground(Service.STOP_FOREGROUND_REMOVE)
        val text=if(result.previewId!=null)"GIF 預覽已完成，點按查看。" else result.message
        runCatching { manager.notify(2,notification(text,false)) }
    }
}
