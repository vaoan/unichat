package app.unichat.service;

import app.unichat.api.Timeline;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.Network;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A spoiler the person revealed stays revealed in that window's rows however often they're asked for ({@link Timeline#reveal}). */
class TimelinesRevealTest {
    private static final Instant NOW = Instant.parse("2026-12-26T10:00:00Z");
    private final ListedService svc = new ListedService();
    private final Chat chat = ListedService.chat("!c", Network.TELEGRAM, "Ana", NOW);
    private final List<String> told = new CopyOnWriteArrayList<>();
    @SuppressWarnings("NullAway.Init") // the @BeforeEach starts them
    private WindowViews views;
    private final Message m = new Message("$s", chat.id(), "@ana", "Ana", false, NOW.minusSeconds(60));

    @BeforeEach
    void start() {
        views = WindowViews.start(svc, WindowStates.inMemory(), new ManualLater(), Clock.fixed(NOW, ZoneId.of("UTC")));
        svc.put(chat);
        m.setBody("antes secreto después");
        m.setHtml("antes <span data-mx-spoiler>secreto</span> después");
        svc.messages.put(chat.id(), new ArrayList<>(List.of(m)));
    }

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        svc.stop();
    }

    private static Timeline.MessageRow row(Timeline t) {
        return t.rows("!c").stream().filter(r -> r instanceof Timeline.MessageRow).map(r -> (Timeline.MessageRow) r).findFirst().orElseThrow();
    }

    private static boolean veiled(Timeline.MessageRow r) {
        return r.content().words().toString().contains("Spoiler[");
    }

    @Test
    void aRevealedSpoilerStaysRevealedEachTimeTheRowsAreAskedAndTheWindowIsTold() {
        Timeline w = views.timeline("w");
        w.onChanged(told::add);
        Timeline.MessageRow before = row(w);
        assertTrue(veiled(before));

        w.reveal("!c", "$s", 0);
        assertEquals(List.of("!c"), told, "the window is told to ask again");
        Timeline.MessageRow after = row(w);
        assertFalse(veiled(after), "what it hid is in its place: " + after.content().words());
        assertTrue(after.content().words().toString().contains("secreto"));
        assertNotEquals(before.revision(), after.revision(), "a new revision: the row is drawn again");
        assertFalse(veiled(row(w)), "and again the next time");
    }

    @Test
    void itsThatWindowsOnlyAndAVeilThatIsntThereChangesNothing() {
        Timeline w = views.timeline("w");
        w.onChanged(told::add);
        w.reveal("!c", "$s", 1);
        w.reveal("!c", "$nadie", 0);
        assertTrue(told.isEmpty());
        assertTrue(veiled(row(w)));

        w.reveal("!c", "$s", 0);
        assertTrue(veiled(row(views.timeline("otra"))), "another window still has it veiled");
        assertFalse(veiled(row(w)));
    }

    @Test
    void aCapturesRowsKeepTheSpoilerVeiledThoughThisWindowRevealedIt() {
        Timeline w = views.timeline("w");
        w.reveal("!c", "$s", 0);
        assertFalse(veiled(row(w)), "revealed here");
        Timeline.MessageRow captured = w.rowsOf("!c", List.of("$s")).stream()
                .filter(r -> r instanceof Timeline.MessageRow).map(r -> (Timeline.MessageRow) r).findFirst().orElseThrow();
        assertTrue(veiled(captured), "a capture is shown to others: what this window revealed stays hidden in it");
    }

    @Test
    void anEditedMessageComesVeiledAgainButAReactionKeepsItRevealed() {
        Timeline w = views.timeline("w");
        w.reveal("!c", "$s", 0);
        m.addReaction("👍", "@bea");
        assertFalse(veiled(row(w)), "a reaction doesn't change what was hidden: still revealed");

        m.setBody("otro secreto");
        m.setHtml("<span data-mx-spoiler>otro secreto</span>");
        assertTrue(veiled(row(w)), "an edit is another text: its spoiler wasn't the one revealed");
    }

    /**
     * Veils lifted at the same moment (the window's thread and the wire's) each lift the first one still veiled: none is
     * lost. A read of the places then a put of them, apart, let two count from the same places and one reveal undo the
     * other; many threads let go together, many rounds, show it.
     */
    @Test
    void veilsLiftedAtTheSameTimeAllStayLifted() throws Exception {
        int hands = 8;
        StringBuilder html = new StringBuilder();
        for (int i = 0; i < hands; i++) html.append("<span data-mx-spoiler>secreto ").append(i).append("</span> ");
        m.setBody("secretos");
        m.setHtml(html.toString());
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(hands);
        try {
            for (int round = 0; round < 200; round++) {
                Timeline w = views.timeline("w" + round); // a window of its own: nothing revealed yet
                java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
                List<java.util.concurrent.Future<?>> lifts = new ArrayList<>();
                for (int i = 0; i < hands; i++) lifts.add(pool.submit(() -> {
                    go.await();
                    w.reveal("!c", "$s", 0); // the first veil this window still shows
                    return null;
                }));
                go.countDown();
                for (java.util.concurrent.Future<?> f : lifts) f.get();
                Timeline.MessageRow r = row(w);
                assertFalse(veiled(r), "round " + round + ": every veil lifted, none lost: " + r.content().words());
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
