package app.unichat.ui.timeline;

import app.unichat.api.Transcript;
import app.unichat.api.Transcription;
import app.unichat.support.BoundedMap;
import app.unichat.ui.FxAsk;
import javafx.application.Platform;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The voice notes' transcripts as this window last heard them from the core: a row reads them here while it's drawn,
 * never the core. One not held yet is asked for off the UI thread (the row shows none meanwhile) and the rows are drawn
 * again when it comes. When the core tells that a transcript moved, the rows are drawn again with what's held, and each
 * note drawn that isn't done is asked again: only those shown are asked, never every one held. UI thread, but
 * {@link #changed}.
 */
final class HeldTranscripts {
    /** The most held: a few long chats' voice notes. */
    private static final int KEPT = 256;
    private final Transcription core;
    private final Runnable redraw;
    /** Each note's transcript as last heard (empty: never transcribed), the least used first. */
    private final Map<String, Optional<Transcript>> held = BoundedMap.byUse(KEPT);
    /** Asked for and not answered yet, each with its ask's number: only the latest's answer is held. */
    private final Map<String, Long> asking = new HashMap<>();
    /** Held, or asked before the core told a change: asked again the next time it's drawn. */
    private final Set<String> stale = new HashSet<>();
    private long asks;

    HeldTranscripts(Transcription core, Runnable redraw) {
        this.core = core;
        this.redraw = redraw;
    }

    /** Whether {@code url}'s transcript is known here; one not known, or told to have moved, is asked for. */
    boolean known(@Nullable String url) {
        if (url == null) return true;
        boolean known = held.containsKey(url);
        if (stale.remove(url) || (!known && !asking.containsKey(url))) ask(url);
        return known;
    }

    /** {@code url}'s transcript as held: null when never transcribed or not known yet ({@link #known}). */
    @Nullable Transcript state(@Nullable String url) {
        Optional<Transcript> t = url == null || !known(url) ? null : held.get(url);
        return t == null ? null : t.orElse(null);
    }

    /**
     * The core told that a transcript moved: the rows drawn again, each note shown that isn't done asked again, and one
     * being asked meanwhile asked again too (its answer may be from before). Any thread.
     */
    void changed() {
        Platform.runLater(() -> {
            held.forEach((url, t) -> { if (!(t.orElse(null) instanceof Transcript.Done)) stale.add(url); });
            stale.addAll(asking.keySet());
            redraw.run();
        });
    }

    /**
     * Asks the core for {@code url}'s transcript. An answer of an ask made before a newer one is dropped (they can come
     * in any order, a read being asked again on a lost connection); a core that didn't answer leaves the note drawn
     * as never transcribed, its button there, and asked again once the core tells a change.
     */
    private void ask(String url) {
        long n = ++asks;
        asking.put(url, n);
        FxAsk.then(() -> Optional.ofNullable(core.state(url)), t -> {
            if (!latest(url, n)) return;
            if (!t.equals(held.put(url, t))) redraw.run();
        }, e -> {
            if (!latest(url, n)) return;
            System.err.println("A voice note's transcript wasn't had from the core: " + e);
            if (held.putIfAbsent(url, Optional.empty()) == null) redraw.run();
        });
    }

    /** Whether ask {@code n} is {@code url}'s latest, now answered. */
    private boolean latest(String url, long n) {
        Long last = asking.get(url);
        if (last == null || last != n) return false;
        asking.remove(url);
        return true;
    }
}
