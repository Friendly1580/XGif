package com.example.xgif

/** Only plain text is shown. Notes never participate in choosing the APK or version. */
internal object ReleaseNotes {
    const val roundFive =
        "• 可從手機匯入影片，沿用時間軸、裁切和 GIF 設定。\n" +
        "• 支援自訂檔名、下載記錄和匯出後分享。\n" +
        "• 新增背景轉換通知、快取管理和設定記憶。\n" +
        "• 外觀可選淺色、深色或跟隨系統。\n" +
        "• 可查看更新內容和錯誤診斷。"

    fun clean(raw: String): String {
        val text = raw.take(8192).replace("\r\n","\n").replace('\r','\n')
            .replace(Regex("[\\p{Cc}&&[^\\n\\t]]|[\\u200B-\\u200F\\u202A-\\u202E\\u2066-\\u2069\\uFEFF]"),"")
            .replace(Regex("(?m)^\\s{0,4}#{1,6}[ \\t]+"),"")
            .replace(Regex("(?m)^[ \\t]*[-*][ \\t]+"),"• ")
            .replace("**","").replace(Regex("\n{3,}"),"\n\n").trim()
        if (text.length <= 1400) return text
        val end = if (text[1399].isHighSurrogate()) 1399 else 1400
        return text.substring(0,end).trimEnd() + "…"
    }

    fun forTag(version: String, tag: String, body: String): String =
        if (tag == "v$version") clean(body) else ""

    fun allowInstall(packageName:String, installed:Int, offered:Int):Boolean =
        packageName=="com.example.xgif" && installed>0 && offered>installed
}
