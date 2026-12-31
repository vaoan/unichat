package app.unichat.ui.timeline;

import app.unichat.api.Transcript;
import app.unichat.api.Transcription;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A voice note's row draws its transcript as the window holds it: each row asked the core for it while being drawn (and
 * a screen reader's text asked again), and a slow core held the window there. One not held is asked off the UI thread
 * and drawn when it comes; only the notes drawn are asked again when the core tells a change, never every one held.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class HeldTranscriptsUiTest {
    @BeforeAll
    static void toolkit() throws InterruptedException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    /** The core's transcripts, by note, counting each ask; one that fails throws, the first held back answers when let go. */
    private static final class Core implements Transcription {
        final Map<String, Transcript> states = new ConcurrentHashMap<>();
        final List<String> asked = new CopyOnWriteArrayList<>();
        volatile boolean failing;
        final CountDownLatch firstAnswers = new CountDownLatch(0);
        volatile CountDownLatch holdFirst = firstAnswers;

        @Override public @Nullable Transcript state(@Nullable String mediaUrl) {
            asked.add(mediaUrl);
            if (failing) throw new IllegalStateException("the core didn't answer in time");
            Transcript now = states.get(mediaUrl);
            if (asked.size() == 1) {
                try {
                    holdFirst.await(); // let go by the test's finally; JUnit's timeout is the limit (src/test/CLAUDE.md)
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return now; // as it was when asked
        }

        @Override public void addListener(Runnable l) { /* tells nothing here */ }

        @Override public void removeListener(Runnable l) { /* nothing to let go */ }

        @Override public void request(String mediaUrl) { /* not asked here */ }

        @Override public void requestAhead(String mediaUrl) { /* not asked here */ }

        @Override public @Nullable String await(String mediaUrl, Duration timeout) { return null; }
    }

    @Test
    void aNoteNotHeldIsAskedOffTheUiThreadOnceAndDrawnWhenItComes() throws InterruptedException {
        Core core = new Core();
        core.states.put("mxc://a", new Transcript.Done("hola"));
        AtomicInteger redrawn = new AtomicInteger();
        HeldTranscripts held = new HeldTranscripts(core, redrawn::incrementAndGet);
        FxWait.onFx(() -> {
            assertFalse(held.known("mxc://a"), "not held yet: the row shows none meanwhile");
            assertNull(held.state("mxc://a"));
        });
        FxWait.settled();
        assertEquals(List.of("mxc://a"), core.asked, "asked once, however many times it was drawn meanwhile");
        assertEquals(1, redrawn.get(), "the rows drawn again when it came");
        FxWait.onFx(() -> {
            assertTrue(held.known("mxc://a"));
            assertEquals(new Transcript.Done("hola"), held.state("mxc://a"));
        });
        FxWait.settled();
        assertEquals(1, core.asked.size(), "held: never asked again while drawing");
    }

    @Test
    void aChangeAsksAgainOnlyTheNotesDrawnThatArentDone() throws InterruptedException {
        Core core = new Core();
        core.states.put("mxc://done", new Transcript.Done("listo"));
        core.states.put("mxc://working", new Transcript.Working("Transcribiendo…"));
        AtomicInteger redrawn = new AtomicInteger();
        HeldTranscripts held = new HeldTranscripts(core, redrawn::incrementAndGet);
        FxWait.onFx(() -> {
            held.known("mxc://done");
            held.known("mxc://working");
        });
        FxWait.settled();
        core.asked.clear();
        core.states.put("mxc://working", new Transcript.Done("ya está"));
        held.changed(); // the core told, from its own thread
        FxWait.settled();
        assertTrue(core.asked.isEmpty(), "told, nothing is asked until a row is drawn: " + core.asked);
        int before = redrawn.get();
        assertTrue(before > 0, "the rows drawn again with what's held");
        FxWait.onFx(() -> {
            assertEquals(new Transcript.Working("Transcribiendo…"), held.state("mxc://working"), "what's held, meanwhile");
            held.known("mxc://done");
        });
        FxWait.settled();
        assertEquals(List.of("mxc://working"), core.asked, "only the one drawn that wasn't done");
        FxWait.onFx(() -> assertEquals(new Transcript.Done("ya está"), held.state("mxc://working")));
    }

    /**
     * A core that didn't answer leaves the note as never transcribed, its button drawn: it stayed "not known" and the
     * row drew nothing until something else was transcribed. It's asked again once the core tells a change.
     */
    @Test
    void aCoreThatDidntAnswerLeavesTheNoteUntranscribedAndIsAskedAgainOnceItTells() throws InterruptedException {
        Core core = new Core();
        core.failing = true;
        AtomicInteger redrawn = new AtomicInteger();
        HeldTranscripts held = new HeldTranscripts(core, redrawn::incrementAndGet);
        FxWait.onFx(() -> held.known("mxc://a"));
        FxWait.settled();
        assertEquals(1, redrawn.get(), "drawn again, as never transcribed");
        FxWait.onFx(() -> {
            assertTrue(held.known("mxc://a"), "known: its button is drawn");
            assertNull(held.state("mxc://a"));
        });
        FxWait.settled();
        assertEquals(1, core.asked.size(), "a core that didn't answer isn't asked at every redraw");
        core.failing = false;
        core.states.put("mxc://a", new Transcript.Done("hola"));
        held.changed();
        FxWait.settled();
        FxWait.onFx(() -> held.known("mxc://a"));
        FxWait.settled();
        assertEquals(2, core.asked.size(), "asked again once the core told");
        FxWait.onFx(() -> assertEquals(new Transcript.Done("hola"), held.state("mxc://a")));
    }

    /**
     * An answer of an ask made before the core told a change never overwrites a newer one: they come in any order (a
     * read is asked again on a lost connection), and the older "transcribing" stayed on a note done since.
     */
    @Test
    void anOlderAnswerComingLastIsDropped() throws Exception {
        Core core = new Core();
        CountDownLatch letGo = new CountDownLatch(1);
        core.holdFirst = letGo;
        core.states.put("mxc://a", new Transcript.Working("Transcribiendo… 95 %"));
        HeldTranscripts held = new HeldTranscripts(core, () -> { });
        try {
            FxWait.onFx(() -> held.known("mxc://a")); // asked: its answer held back
            FxWait.until("the first ask reached the core", () -> core.asked.size() == 1);
            core.states.put("mxc://a", new Transcript.Done("hola"));
            held.changed();
            FxWait.onFx(() -> held.known("mxc://a")); // drawn again: asked again
            FxWait.until("the newer answer drawn", () -> FxWait.fx(() -> new Transcript.Done("hola").equals(held.state("mxc://a"))));
        } finally {
            letGo.countDown(); // the older answer comes now
        }
        FxWait.settled();
        FxWait.onFx(() -> assertEquals(new Transcript.Done("hola"), held.state("mxc://a"), "the newer kept"));
        assertEquals(2, core.asked.size());
    }
}
