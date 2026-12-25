package com.example.xgif

import kotlinx.coroutines.*
import java.io.File
import java.net.URI
import javax.net.ssl.HttpsURLConnection

object BiliPreview {
    fun allowed(url: String): Boolean = runCatching {
        val address = URI(url)
        val host = address.host.lowercase()
        address.scheme == "https" && address.userInfo == null && address.port in listOf(-1,443) &&
            listOf("bilivideo.com","bilivideo.cn","bilibili.com").any { host.endsWith(".$it") }
    }.getOrDefault(false)

    fun candidates(options: List<Quality>) = options.filter { it.preview?.let(::allowed) == true }
        .sortedWith(compareBy<Quality> { !it.avc }.thenBy { it.height }).distinctBy { it.preview }

    suspend fun save(q: Quality, file: File, report: (Int)->Unit) {
        var url = requireNotNull(q.preview)
        var redirects = 0
        var offset = 0L
        val limit = 160L*1024*1024
        file.outputStream().buffered().use { out ->
            val bytes = ByteArray(65536)
            var last = -1
            while (true) {
                currentCoroutineContext().ensureActive()
                require(allowed(url))
                SharedVideo.checkHost(url)
                val c = URI(url).toURL().openConnection() as HttpsURLConnection
                try {
                    c.instanceFollowRedirects = false
                    c.connectTimeout = 8000
                    c.readTimeout = 15000
                    q.headers.forEach { (k,v) -> c.setRequestProperty(k,v) }
                    c.setRequestProperty("Referer",q.headers["Referer"] ?: "https://www.bilibili.com/")
                    c.setRequestProperty("Accept-Encoding","identity")
                    c.setRequestProperty("Range","bytes=$offset-")
                    val code = c.responseCode
                    if (code in listOf(301,302,303,307,308)) {
                        require(++redirects <= 4)
                        url = URI(url).resolve(requireNotNull(c.getHeaderField("Location"))).toString()
                        continue
                    }
                    check(code == 206 || (code == 200 && offset == 0L)) { "HTTP $code" }
                    val total = if (code == 206) {
                        val range = c.getHeaderField("Content-Range").orEmpty()
                        require(range.startsWith("bytes $offset-"))
                        range.substringAfter('/').toLong()
                    } else c.contentLengthLong
                    check(total <= limit) { "160 MB" }
                    val before = offset
                    c.inputStream.use { input ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = input.read(bytes)
                            if (n < 0) break
                            offset += n
                            check(offset <= limit) { "160 MB" }
                            out.write(bytes,0,n)
                            val pct = if (total > 0) (100*offset/total).toInt().coerceAtMost(99) else 0
                            if (pct != last) { report(pct); last = pct }
                        }
                    }
                    check(offset > before)
                    if (total == offset || total < 0) break
                    check(code == 206 && offset < total)
                } finally { c.disconnect() }
            }
        }
    }
}
