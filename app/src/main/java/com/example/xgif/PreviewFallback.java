package com.example.xgif;

import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.Predicate;

/** One fetch, with candidates already filtered and ranked by BiliPreview. */
final class PreviewFallback<T> {
    private final List<T> sources;
    private final Predicate<T> hasSound;
    private int attempts;
    private boolean backup;

    PreviewFallback(List<T> sources, Predicate<T> hasSound) {
        this.sources = sources;
        this.hasSound = hasSound;
    }

    T next(boolean active) {
        requireActive(active);
        if (attempts >= 2 || attempts >= sources.size()) return null;
        int index = attempts++;
        // Keep the original first choice. A missing/failed track makes
        // a self-contained stream preferable for the remaining attempt.
        if (backup) {
            for (int i = index; i < sources.size(); i++) {
                if (hasSound.test(sources.get(i))) return sources.get(i);
            }
        }
        return sources.get(index);
    }

    void rememberSilent() {
        backup = true;
    }

    boolean hasBackup() {
        return backup;
    }

    static void requireActive(boolean active) {
        if (!active) throw new CancellationException("Preview cancelled");
    }

    static void checkFailure(Exception failure, boolean active) {
        if (failure instanceof CancellationException) throw (CancellationException) failure;
        requireActive(active);
    }
}
