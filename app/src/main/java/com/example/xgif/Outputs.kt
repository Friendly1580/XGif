package com.example.xgif

import android.app.AlertDialog
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.text.format.Formatter
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal object Outputs {
    fun name(input:String, defaultName:String, mp4:Boolean) = OutputPolicy.name(input,defaultName,mp4)

    // This runs on the conversion worker. Ask the provider for names and IDs in a
    // single pass instead of a separate binder call for every file in Downloads.
    fun create(folder:DocumentFile,mime:String,name:String,ctx:Context?=null):DocumentFile {
        val existing=mutableListOf<String>()
        val ids=mutableSetOf<String>()
        if(ctx!=null && DocumentsContract.isTreeUri(folder.uri)){
            val children=DocumentsContract.buildChildDocumentsUriUsingTree(folder.uri,
                DocumentsContract.getDocumentId(folder.uri))
            val columns=arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val cursor=ctx.contentResolver.query(children,columns,null,null,null)
                ?: error("無法讀取保存位置，請重新選擇資料夾。")
            cursor.use {
                while(it.moveToNext()){
                    ids.add(it.getString(0))
                    it.getString(1)?.let(existing::add)
                }
                check(!it.extras.getBoolean(DocumentsContract.EXTRA_LOADING,false)){
                    "資料夾仍在載入，請稍後重試。"
                }
            }
        }else{
            for(child in folder.listFiles()){
                child.name?.let(existing::add)
                ids.add(child.uri.toString())
            }
        }
        val candidate=OutputPolicy.available(name,existing)
        val doc=folder.createFile(mime,candidate) ?: error("無法建立新檔案，請確認資料夾權限。")
        val id=if(ctx!=null && DocumentsContract.isTreeUri(folder.uri))
            DocumentsContract.getDocumentId(doc.uri) else doc.uri.toString()
        check(id !in ids) { "保存位置傳回了已有檔案，請更改檔名。" }
        return doc
    }

    private fun prefs(ctx:Context)=ctx.getSharedPreferences("saved_outputs",Context.MODE_PRIVATE)
    private fun read(ctx:Context):List<SavedOutput> {
        val array=runCatching { JSONArray(prefs(ctx).getString("entries","[]") ?: "[]") }.getOrNull()
            ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o=array.optJSONObject(i) ?: return@mapNotNull null
            val uri=o.optString("uri")
            val mime=o.optString("mime")
            if(!uri.startsWith("content://") || (mime!="image/gif" && mime!="video/mp4")) null
            else SavedOutput(uri,o.optString("name"),mime,o.optLong("bytes"),o.optLong("time"))
        }
    }
    @Synchronized private fun change(ctx:Context,update:(List<SavedOutput>)->List<SavedOutput>){
        val records=JSONArray()
        for(item in update(read(ctx))) records.put(JSONObject()
            .put("uri",item.uri).put("name",item.name).put("mime",item.mime)
            .put("bytes",item.bytes).put("time",item.time))
        prefs(ctx).edit().putString("entries",records.toString()).apply()
    }
    fun record(ctx:Context,uri:Uri,mime:String,name:String,bytes:Long) {
        val saved=SavedOutput(uri.toString(),name,mime,bytes,System.currentTimeMillis())
        change(ctx){ OutputPolicy.add(it,saved) }
    }

    fun share(ctx:Context,uri:Uri,mime:String) = launchFile(ctx,uri,mime,true)
    private fun launchFile(ctx:Context,uri:Uri,mime:String,send:Boolean) {
        try {
            val intent=if(send) Intent(Intent.ACTION_SEND).apply {
                type=mime
                putExtra(Intent.EXTRA_STREAM,uri)
                clipData=ClipData.newRawUri("XGIF",uri)
            } else Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val target=if(send)Intent.createChooser(intent,"分享檔案") else intent
            if(ctx !is android.app.Activity)target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ctx.startActivity(target)
        } catch(_:Exception) {
            Toast.makeText(ctx,"無法開啟此檔案，請確認檔案權限或是否有支援的 App。",Toast.LENGTH_LONG).show()
        }
    }

    private fun use(a:ComponentActivity,item:SavedOutput,send:Boolean){
        a.lifecycleScope.launch {
            val uri=Uri.parse(item.uri)
            val accessible=withContext(Dispatchers.IO){
                runCatching { DocumentFile.fromSingleUri(a,uri)?.canRead()==true }.getOrDefault(false)
            }
            if(a.isFinishing || a.isDestroyed)return@launch
            if(accessible)launchFile(a,uri,item.mime,send)
            else Toast.makeText(a,"找不到檔案或權限已失效，請重新選擇原保存資料夾。",Toast.LENGTH_LONG).show()
        }
    }

    private fun actions(a:ComponentActivity,item:SavedOutput) {
        AlertDialog.Builder(a).setTitle(item.name)
            .setItems(arrayOf("開啟","分享","移除紀錄（保留檔案）")){_,index->
                when(index){
                    0,1 -> use(a,item,index==1)
                    2 -> {
                        change(a) { it-item }
                        history(a)
                    }
                }
            }.setNegativeButton("返回"){_,_->history(a)}.show()
    }
    fun history(activity:ComponentActivity) {
        val items=read(activity)
        val dialog=AlertDialog.Builder(activity).setTitle("下載與匯出紀錄").setNegativeButton("關閉",null)
        if(items.isEmpty()) dialog.setMessage("尚無紀錄。成功保存後，這裡會列出最近 100 個檔案。")
        else {
            val date=DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT)
            val rows=object:ArrayAdapter<SavedOutput>(activity,android.R.layout.simple_list_item_2,android.R.id.text1,items){
                override fun getView(position:Int,convertView:View?,parent:ViewGroup):View {
                    val row=super.getView(position,convertView,parent)
                    val item=items[position]
                    requireNotNull(row.findViewById<TextView>(android.R.id.text1)).apply {
                        text=item.name
                        maxLines=1
                        ellipsize=android.text.TextUtils.TruncateAt.MIDDLE
                    }
                    requireNotNull(row.findViewById<TextView>(android.R.id.text2)).text=
                        date.format(Date(item.time))+" · "+Formatter.formatFileSize(activity,item.bytes)
                    return row
                }
            }
            dialog.setAdapter(rows){_,index->actions(activity,items[index])}
            dialog.setNeutralButton("清除紀錄"){_,_->
                AlertDialog.Builder(activity).setTitle("清除這些紀錄？")
                    .setMessage("手機內的 GIF 和影片會保留。")
                    .setPositiveButton("清除"){_,_->change(activity){ it-items.toSet() }}
                    .setNegativeButton("取消"){_,_->history(activity)}.show()
            }
        }
        dialog.show()
    }
}
