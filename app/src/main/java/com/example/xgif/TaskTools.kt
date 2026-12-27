package com.example.xgif

import java.io.File
import java.io.IOException
import java.net.*

internal object TaskTools {
    private val percent=Regex("""(?<![\d.])(\d{1,3})%""")
    fun progress(message:String)=percent.find(message)?.groupValues?.get(1)?.toIntOrNull()?.takeIf{it<=100}

    // Never include exception messages, filenames, URLs or headers in copied diagnostics.
    fun diagnosis(e:Throwable):String {
        val causes=generateSequence(e){it.cause}.take(6).toList()
        val detail=causes.joinToString(" "){it.message.orEmpty()}.lowercase()
        fun has(vararg text:String)=text.any{it in detail}
        return when {
            has("大於 2 gib","超過 2 gb","超過 2 gib","2 gb 上限","2 gib 上限","2048 mb")->"I02 · 影片過大，請選用 2 GiB 以內的檔案。"
            has("enospc","no space","空間","storage full")->"S01 · 儲存空間不足，請清理快取或騰出空間。"
            causes.any{it is SecurityException} || has("permission denied","資料夾","保存位置","權限不足","無法建立 mp4","無法建立 gif")->"S02 · 無法存取檔案，請重新選擇影片或保存資料夾。"
            has("檔名","同名")->"S03 · 請縮短檔名或改用其他名稱。"
            has("超標","仍超過","上限則","200 mb","max-filesize","larger than max")->"G01 · 檔案超出容量限制，請縮短片段或調整畫質。"
            has("暫存檔已失效","已過期","重新匯入","已清除")->"I01 · 暫存已失效，請重新匯入影片或產生預覽。"
            causes.any{it is SocketTimeoutException || it is UnknownHostException || it is ConnectException} ||
              has("timed out","timeout","unreachable","resolve host","network")->"N01 · 連線失敗，請檢查網絡或稍後重試。"
            has("403","401","429","sign in","login","private video","登入")->"N02 · 來源限制存取或請求過多，請確認影片公開或稍後再試。"
            has("404","unsupported url","no video","not available","影片序號","找不到影片")->"N03 · 找不到影片，請核對連結及序號，或更新擷取引擎。"
            has("requested format","format is not available","畫質")->"N04 · 找不到相容畫質，請改為自動選擇。"
            has("gif 編碼","影格","調色盤","選定時間","可用畫面")->"G02 · 無法產生 GIF，請調整片段起點、長度或寬度。"
            has("codec","解碼","編碼","格式","mp4","mux","video track") ||
              causes.any{it.javaClass.simpleName=="ExportException"}->"V01 · 影片解碼或匯出失敗，請試用 H.264 / AAC 影片或較低畫質。"
            causes.any{it is IOException}->"S04 · 讀寫中斷，請檢查檔案及可用空間。"
            else->"X01 · 處理未完成，請重試或更換來源；網上影片可嘗試更新擷取引擎。"
        }
    }
}

/** Only disposable working data managed by this app. No traversal of update APKs or user folders. */
internal object WorkCache {
    private val pattern=Regex("""(job|preview|gif-draft|gif-source)-[0-9a-fA-F-]{36}(\.[A-Za-z0-9]+)?""")
    fun owned(dir:File)=dir.listFiles().orEmpty().filter {
        (it.name=="imports" || it.name.matches(pattern)) && !java.nio.file.Files.isSymbolicLink(it.toPath())
    }
    private fun visit(f:File,delete:Boolean):Long {
        if(java.nio.file.Files.isSymbolicLink(f.toPath()))return 0
        if(f.isDirectory){
            val bytes=f.listFiles().orEmpty().sumOf { visit(it,delete) }
            if(delete)f.delete()
            return bytes
        }
        val bytes=f.length()
        return if(!delete || f.delete())bytes else 0
    }
    fun size(dir:File)=owned(dir).sumOf{visit(it,false)}
    fun clear(dir:File)=owned(dir).sumOf{visit(it,true)}
}
