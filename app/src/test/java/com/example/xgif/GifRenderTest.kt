package com.example.xgif

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GifRenderTest {
    @get:Rule val temp=TemporaryFolder()
    private val q=GifQuality(320,256,0)
    private val plan=GifPlan(q,50,0,0,false,0L)
    private fun fixture(action:suspend (GifRender,File)->Unit){
        val path=System.getenv("XGIF_TEST_FFMPEG") ?: "/usr/bin/ffmpeg"
        val ff=File(path)
        org.junit.Assume.assumeTrue(ff.canExecute())
        val input=File(temp.root,"clip.mp4")
        val process=ProcessBuilder(path,"-nostdin","-loglevel","error","-f","lavfi","-i",
            "testsrc2=size=320x240:rate=25:duration=5","-threads","1","-c:v","mpeg4",input.path)
            .redirectErrorStream(true).start()
        val log=process.inputStream.bufferedReader().readText()
        assertEquals(log,0,process.waitFor())
        runBlocking{ action(GifRender(ff,"",temp.root){},input) }
    }
    @Test fun customAndNaturalSpeed()=fixture{encoder,input->
        val a=encoder.render(input,1000,2400,null,plan,false)
        assertTrue(a.summary,a.summary.contains("35 幀") && a.summary.contains("0.70 秒"))
        val b=encoder.render(input,1000,2400,null,plan.copy(fps=0),false)
        assertTrue(b.summary,b.summary.contains("35 幀") && b.summary.contains("1.40 秒"))
    }
    @Test fun cropAndBounce()=fixture{encoder,input->
        val a=encoder.render(input,0,1400,CropBox(.25f,0f,.5f,1f),plan.copy(direction=2,loops=3),false)
        assertTrue(a.summary,a.summary.contains("160 × 240") && a.summary.contains("68 幀") && a.summary.contains("3 次"))
    }
    @Test fun capUsesActualFile()=fixture{encoder,input->
        val a=encoder.render(input,0,1400,null,plan.copy(limit=180000L),false)
        assertTrue(a.summary,a.file.length() in 32..180000L && a.summary.contains("已自動調整"))
        try{
            encoder.render(input,0,1400,null,plan.copy(limit=1L),false)
            fail("oversized result")
        }catch(e:IllegalStateException){assertTrue(e.message.orEmpty().contains("未儲存"))}
    }
    @Test fun sampleAndCompression()=fixture{encoder,input->
        val a=encoder.render(input,0,5000,null,plan.copy(quality=GifQuality(200,64,1)),true)
        assertTrue(a.summary,a.summary.contains("抽樣"))
        assertTrue(plan.estimate(a.file.length(),5000)>a.file.length())
    }
    @Test fun automaticCompressionHasBounds(){
        assertNull(q.smaller(499,500))
        assertNull(q.smaller(999,0))
        assertNull(GifQuality(100,32,2).smaller(999,10))
        assertEquals(GifQuality(100,128,1),q.smaller(100000,1))
        assertEquals(10000L,plan.estimate(10000,2000))
    }
}
