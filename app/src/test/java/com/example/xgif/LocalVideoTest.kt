package com.example.xgif

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.InputStream

class LocalVideoTest {
    @get:Rule val tmp=TemporaryFolder()
    private val root get()=tmp.root.canonicalFile

    @Test fun unknownLengthIsCopiedAndReopenable()=runBlocking {
        val bytes=ByteArray(280007){it.toByte()}
        val file=LocalVideo.newFile(root)
        LocalVideo.copy(bytes.inputStream(),file,-1L){_,_->}
        assertArrayEquals(bytes,LocalVideo.requireFile(root,file).readBytes())
    }

    @Test fun emptyTruncatedOrOversizedFilesAreRejected()=runBlocking {
        for((count,size) in listOf(0 to -1L,12 to 120L,50 to 2147483649L)){
            val file=LocalVideo.newFile(root)
            try {
                LocalVideo.copy(ByteArray(count).inputStream(),file,size){_,_->}
                fail("accepted invalid file")
            }catch(_:LocalVideo.Problem){}
            assertFalse(file.exists())
            assertFalse(File(file.path+".part").exists())
        }
    }

    @Test fun interruptedProviderCannotLeaveAPartialImport()=runBlocking {
        val file=LocalVideo.newFile(root)
        val input=object:InputStream(){
            var total=0
            override fun read():Int {
                if(++total>140000)throw CancellationException("cancelled")
                return 42
            }
        }
        try{
            LocalVideo.copy(input,file,-1){_,_->}
            fail("ignored cancellation")
        }catch(_:CancellationException){}
        assertFalse(file.exists())
        assertFalse(File(file.path+".part").exists())
    }

    @Test fun onlyFinishedFilesInsidePrivateImportFolderCanBeReopened() {
        val file=LocalVideo.newFile(root)
        file.parentFile!!.mkdirs()
        val escaped=File(root,file.name)
        val partial=File(file.path+".part")
        escaped.writeText("private")
        partial.writeText("incomplete")
        for(invalid in listOf(file,escaped,partial,File(file.parentFile,"../"+file.name))){
            assertTrue(runCatching { LocalVideo.requireFile(root,invalid) }.exceptionOrNull() is LocalVideo.Problem)
        }
    }
}
