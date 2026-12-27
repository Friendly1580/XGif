package com.example.xgif

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.*

internal object Diagnostics {
    private fun prefs(ctx:Context)=ctx.getSharedPreferences("diagnostics",0)
    fun log(ctx:Context,step:String,error:Throwable):String {
        val reason=TaskTools.diagnosis(error)
        val stamp=SimpleDateFormat("MM-dd HH:mm",Locale.US).format(Date())
        val record="$stamp  $step\n$reason"
        prefs(ctx).edit().putString("last",record).apply()
        return reason
    }
    fun show(ctx:Context) {
        val record=prefs(ctx).getString("last",null)
        val version=ctx.packageManager.getPackageInfo(ctx.packageName,0).versionName
        val report="XGIF $version · Android ${Build.VERSION.RELEASE} · ${Build.SUPPORTED_ABIS.firstOrNull()}\n"+
            "剩餘空間：${ctx.cacheDir.usableSpace/1048576L} MiB\n\n"+(record ?: "目前沒有錯誤記錄。")
        AlertDialog.Builder(ctx).setTitle("最近一次錯誤診斷")
            .setMessage(report+"\n\n只保留最近一次診斷，不記錄網址或檔名。")
            .setPositiveButton("關閉",null)
            .setNegativeButton("複製診斷"){_,_->
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("XGIF",report))
                Toast.makeText(ctx,"已複製診斷資料",Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("清除"){_,_->prefs(ctx).edit().remove("last").apply()}.show()
    }
}
