package com.example.xgif

import java.net.URI
import java.net.InetAddress

object SharedVideo {
    fun normalize(text: String): String {
        val link = Regex("""https?://[^\s<>"【】「」。，！、]+""", RegexOption.IGNORE_CASE)
            .find(text)?.value?.trimEnd('.', ',', ')', '）', ']', ';', '！', '」')
            ?: error("請貼上包含影片網址的分享文字。")
        val uri = URI(link)
        val host = uri.host?.lowercase() ?: error("網址格式錯誤。")
        require(uri.userInfo == null && uri.port == -1 && host.matches(Regex("""[a-z0-9.-]+\.[a-z]{2,}"""))
            && !host.endsWith(".local") && !host.endsWith(".localhost")) { "請使用公開影片網址。" }
        if (host in listOf("x.com","twitter.com","mobile.x.com","mobile.twitter.com","www.x.com","www.twitter.com"))
            return XLink.normalize(link)
        return "https://" + uri.rawAuthority + uri.rawPath + (uri.rawQuery?.let { "?$it" } ?: "")
    }

    fun checkHost(url: String) {
        require(InetAddress.getAllByName(URI(url).host).all {
            !it.isLoopbackAddress && !it.isAnyLocalAddress && !it.isSiteLocalAddress &&
                !it.isLinkLocalAddress && !it.isMulticastAddress && (it.address[0].toInt() and 254 != 252 || it.address.size != 16)
        }) { "請使用公開影片網址。" }
    }

    fun format(id: String, silent: Boolean, mp4: Boolean): String {
        require(id.matches(Regex("[a-zA-Z0-9_.-]{1,100}")))
        return if (mp4 && silent) "$id+ba[ext=m4a]/$id+ba/$id" else id
    }

    fun time(ms: Int): String = "%d.%03d".format(java.util.Locale.US, ms / 1000, ms % 1000)
}
