package com.example.xgif

import java.io.File
import java.io.IOException
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PreviewCacheTest {
    @get:Rule val temp = TemporaryFolder()
    private val file get() = File(temp.root, "preview.mp4")
    private val backup get() = File(temp.root, "picture.mp4")
    private val merged get() = File(temp.root, "combined.mp4")
    private val attempts = mutableListOf<String>()
    private var published = 0
    private val failures = mutableListOf<Boolean>()

    private suspend fun fetch(
        sources: List<String>,
        mux: suspend (File) -> Boolean
    ) = tryPreviews(sources, file, backup, merged, { true },
        download = { id ->
            assertFalse(file.exists())
            assertFalse(merged.exists())
            attempts.add(id)
            file.writeText(id)
            if (id == "broken") throw IOException()
            id == "audio"
        },
        onVideo = { published++ },
        combine = mux,
        failed = { _, merging -> failures.add(merging) },
        hasSound = { it == "audio" })

    @Test fun failedMergeThenAudibleSource() = runBlocking {
        val got = fetch(listOf("first","silent","audio")) {
            merged.writeText("partial")
            throw IOException()
        }
        assertEquals(listOf("first","audio"), attempts)
        assertEquals(listOf(true), failures)
        assertEquals("audio", got!!.readText())
        assertEquals("first", backup.readText())
        assertEquals(1, published)
        assertFalse(merged.exists())
    }

    @Test fun secondMergeDoesNotReplaceThumbnailSource() = runBlocking {
        val got = fetch(listOf("first","second")) { video ->
            merged.writeText(video.readText())
            if (video == backup) error("mux")
            true
        }
        assertEquals(merged, got)
        assertEquals("second", merged.readText())
        assertEquals("first", backup.readText())
        assertEquals(1, published)
        assertFalse(file.exists())
    }

    @Test fun missingTrackAndDownloadFailureLeaveBackupForEngine() = runBlocking {
        assertNull(fetch(listOf("first","broken")) { false })
        assertEquals(listOf("first","broken"), attempts)
        assertEquals(listOf(false), failures)
        assertEquals("first", backup.readText())
        assertFalse(file.exists())
    }

    @Test fun cancellationDuringMergeStopsBeforeNextDownload() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val worker = launch {
            fetch(listOf("first","audio")) {
                merged.writeText("partial")
                started.complete(Unit)
                awaitCancellation()
            }
        }
        withTimeout(5000) { started.await() }
        worker.cancelAndJoin()
        assertTrue(worker.isCancelled)
        assertEquals(listOf("first"), attempts)
        assertTrue(failures.isEmpty())
        assertFalse(merged.exists())
    }

    @Test fun explicitCancellationIsNotSwallowed() = runBlocking {
        val signal = CancellationException("stop")
        try {
            fetch(listOf("first","audio")) { throw signal }
            fail("Cancellation was swallowed")
        } catch (e: CancellationException) {
            assertSame(signal, e)
        }
        assertEquals(listOf("first"), attempts)
        assertTrue(failures.isEmpty())
    }
}
