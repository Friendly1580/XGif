package com.example.xgif;

import java.util.Arrays;
import java.util.concurrent.CancellationException;
import org.junit.Test;
import static org.junit.Assert.*;

public class PreviewFallbackTest {
    private PreviewFallback<String> plan(String... ids) {
        return new PreviewFallback<>(Arrays.asList(ids), id -> id.startsWith("audio"));
    }

    @Test public void mergeFailurePrefersLaterAudibleWithinBudget() {
        PreviewFallback<String> p = plan("silent", "silent2", "audio1", "audio2");
        assertEquals("silent", p.next(true));
        p.rememberSilent();
        PreviewFallback.checkFailure(new IllegalStateException("mux"), true);
        assertEquals("audio1", p.next(true));
        assertTrue(p.hasBackup());
        assertNull(p.next(true));
    }

    @Test public void secondVideoCanStillMergeWhenNoMuxedSourceExists() {
        PreviewFallback<String> p = plan("silent", "silent2");
        assertEquals("silent", p.next(true));
        p.rememberSilent();
        assertEquals("silent2", p.next(true));
        assertNull(p.next(true));
    }

    @Test public void downloadFailurePreservesCodecOrder() {
        PreviewFallback<String> p = plan("bad", "avc", "audio");
        assertEquals("bad", p.next(true));
        PreviewFallback.checkFailure(new IllegalArgumentException(), true);
        assertEquals("avc", p.next(true));
        assertNull(p.next(true));
    }

    @Test public void emptyAndSingleSourceExhaustion() {
        assertNull(plan().next(true));
        PreviewFallback<String> p = plan("silent");
        assertEquals("silent", p.next(true));
        p.rememberSilent();
        assertNull(p.next(true));
    }

    @Test public void cancellationIsNotAMergeFailure() {
        CancellationException cancelled = new CancellationException();
        assertSame(cancelled, assertThrows(CancellationException.class,
                () -> PreviewFallback.checkFailure(cancelled, true)));
    }

    @Test public void closedDuringIoStopsRetry() {
        assertThrows(CancellationException.class,
                () -> PreviewFallback.checkFailure(new java.io.IOException(), false));
    }

    @Test public void cancellationBeforeEngineEvenWhenExhausted() {
        PreviewFallback<String> p = plan("silent");
        p.next(true);
        p.rememberSilent();
        assertThrows(CancellationException.class, () -> p.next(false));
    }
}
