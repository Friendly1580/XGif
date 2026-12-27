package com.example.xgif

import java.io.File
import java.net.SocketTimeoutException
import java.nio.file.Files
import java.util.UUID
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TaskToolsTest {
    @get:Rule val tmp=TemporaryFolder()
    @Test fun notificationUsesKnownProgressOnly(){
        assertEquals(0,TaskTools.progress("下載 0%"))
        assertEquals(74,TaskTools.progress("正在下載影片：74%"))
        assertEquals(100,TaskTools.progress("下載 100%"))
        assertNull(TaskTools.progress("正在編碼 · 寬度 720 px"))
        assertNull(TaskTools.progress("錯誤 1000%"))
        assertNull(TaskTools.progress("錯誤 101%"))
    }
    @Test fun diagnosticsNeverCopySensitiveProviderMessages(){
        val text="https://host/private.mp4?token=secret content://provider/user/123"
        for(e in listOf(SecurityException(text),RuntimeException("HTTP Error 403 $text"),Exception(text))){
            val detail=TaskTools.diagnosis(e)
            assertFalse(detail.contains("private"))
            assertFalse(detail.contains("123"))
            assertFalse(detail.contains("secret"))
        }
    }
    @Test fun adviceDistinguishesNetworkStorageAndEncoding(){
        assertTrue(TaskTools.diagnosis(RuntimeException(SocketTimeoutException())).startsWith("N01"))
        assertTrue(TaskTools.diagnosis(Exception("ENOSPC")).startsWith("S01"))
        assertTrue(TaskTools.diagnosis(Exception("GIF 編碼失敗")).startsWith("G02"))
        assertTrue(TaskTools.diagnosis(Exception("影片大於 2 GiB")).startsWith("I02"))
    }
    @Test fun cleanupIsScopedAndPreservesUpdateAndSavedFiles(){
        val root=tmp.root
        val uid=UUID.randomUUID()
        val files=listOf("job-$uid/clip.mp4","imports/$uid.video","gif-draft-$uid.gif","gif-source-$uid.webm","preview-$uid/track.m4a")
        val keep=listOf("updates/new.apk","preview-family.mp4","saved/output.gif","local.mp4")
        for(path in files+keep){
            val f=File(root,path);f.parentFile!!.mkdirs();f.writeBytes(ByteArray(17))
        }
        assertEquals(85L,WorkCache.size(root))
        assertEquals(85L,WorkCache.clear(root))
        assertEquals(0L,WorkCache.clear(root))
        assertTrue(files.none{File(root,it).exists()})
        assertTrue(keep.all{File(root,it).length()==17L})
    }
    @Test fun cleanupNeverFollowsLinksOutsideWorkingFolder(){
        val original=tmp.newFile("keep.mp4").apply{writeText("original")}
        val imports=tmp.newFolder("imports")
        Files.createSymbolicLink(File(imports,"source").toPath(),original.toPath())
        WorkCache.clear(tmp.root)
        assertEquals("original",original.readText())
    }
}
