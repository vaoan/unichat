package app.unichat.service;

import app.unichat.api.Timeline;
import app.unichat.api.Timeline.PinsView;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A chat's older history and its pinned bar, as the core keeps them for every window ({@link Timeline}). */
class OpenChatsTest {
    private static final Instant NOW = Instant.parse("2026-12-26T10:00:00Z");

    /** A chat with {@code pages} pages of ten older messages each, loaded only when asked, each load held until let go. */
    static final class PagedService extends ListedService {
        final AtomicInteger loads = new AtomicInteger();
        final List<CompletableFuture<Boolean>> going = new CopyOnWriteArrayList<>();
        volatile boolean hold;
        final AtomicInteger pages = new AtomicInteger();
        volatile boolean fail;

        void start(String chatId, int newest, int pagesLeft) {
            List<Message> ms = new ArrayList<>();
            for (int i = 0; i < newest; i++) ms.add(message(chatId, 1000 + i));
            messages.put(chatId, ms);
            pages.set(pagesLeft);
        }

        static Message message(String chatId, int n) {
            Message m = new Message("$" + n, chatId, "@ana", "Ana", false, NOW.minusSeconds(100_000 - n * 60L));
            m.setBody("mensaje " + n);
            return m;
        }

        @Override public boolean hasOlder(String chatId) { return pages.get() > 0; }

        @Override
        public CompletableFuture<Boolean> loadOlder(String chatId) {
            loads.incrementAndGet();
            CompletableFuture<Boolean> f = new CompletableFuture<>();
            going.add(f);
            if (!hold) let(chatId, f);
            return f;
        }

        void let(String chatId, CompletableFuture<Boolean> f) {
            if (fail) {
                f.completeExceptionally(new IllegalStateException("no connection"));
                return;
            }
            List<Message> ms = messages.get(chatId);
            int first = app.unichat.Present.of(app.unichat.support.Numbers.intOf(java.util.Objects.requireNonNull(ms).getFirst().id().substring(1)));
            List<Message> page = new ArrayList<>();
            for (int i = first - 10; i < first; i++) page.add(message(chatId, i));
            ms.addAll(0, page);
            f.complete(pages.decrementAndGet() > 0);
        }
    }

    private final PagedService svc = new PagedService();
    @SuppressWarnings("NullAway.Init") // the @BeforeEach starts them: a constructor that throws leaves the test half made (SpotBugs)
    private WindowViews views;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach starts it
    private Timeline timeline;
    private final Chat chat = ListedService.chat("!c", Network.TELEGRAM, "Ana", NOW);
    private final List<String> told = new CopyOnWriteArrayList<>();

    @BeforeEach
    void start() {
        views = WindowViews.start(svc, WindowStates.inMemory(), new ManualLater(), Clock.fixed(NOW, ZoneId.of("UTC")));
        timeline = views.timeline("w");
        svc.put(chat);
        timeline.onChanged(told::add);
    }

    @AfterEach
    void stop() {
        PinnedMessages pins = PinnedMessages.get();
        for (var p : pins.of(pins.keyFor(chat))) pins.unpin(pins.keyFor(chat), p.messageId());
        WindowViews.forget(svc);
        svc.stop();
    }

    @Test
    void theBarShowsWhileThereIsMoreAndSaysWhenItLoads() throws Exception {
        svc.start("!c", 30, 2);
        svc.hold = true;
        assertTrue(timeline.older("!c").shown());
        assertEquals(I18n.t("thread.older"), timeline.older("!c").label());
        CompletableFuture<Boolean> first = timeline.loadOlder("!c");
        assertTrue(timeline.older("!c").loading());
        assertEquals(I18n.t("thread.olderLoading"), timeline.older("!c").label());
        assertSame(first, timeline.loadOlder("!c"), "a second ask joins the load going");
        assertEquals(1, svc.loads.get(), "one load at a time");
        svc.let("!c", svc.going.getFirst());
        assertTrue(first.get());
        assertFalse(timeline.older("!c").loading());
        assertTrue(told.contains("!c"), "the window is told, to draw it again");
    }

    @Test
    void aWindowThatFailsAsItIsToldNeitherHoldsTheLoadNorTheOthers() throws Exception {
        svc.start("!c", 30, 2);
        views.timeline("gone").onChanged(id -> { throw new IllegalStateException("its connection went"); });
        svc.hold = true;
        CompletableFuture<Boolean> load = timeline.loadOlder("!c");
        svc.let("!c", svc.going.getFirst());
        assertTrue(load.isDone(), "answered, whatever the windows told did");
        assertTrue(load.get());
        assertFalse(timeline.older("!c").loading());
        assertTrue(told.contains("!c"), "the other window is still told");
    }

    @Test
    void atTheStartTheBarGoes() throws Exception {
        svc.start("!c", 30, 1);
        assertFalse(timeline.loadOlder("!c").get(), "nothing more");
        assertFalse(timeline.older("!c").shown());
        assertFalse(timeline.loadOlder("!c").get());
        assertEquals(1, svc.loads.get(), "nothing asked past the start");
    }

    @Test
    void aShortChatLoadsMoreByItselfWhenOpened() throws Exception {
        svc.start("!c", OpenChats.FEW - 1, 3);
        timeline.opened("!c");
        assertEquals(1, svc.loads.get());
        svc.start("!c", OpenChats.FEW, 3);
        timeline.opened("!c");
        assertEquals(1, svc.loads.get(), "enough to scroll: it waits for the person");
    }

    @Test
    void aLoadThatFailsSaysWhy() throws Exception {
        svc.start("!c", 30, 2);
        svc.fail = true;
        ExecutionException e = assertThrows(ExecutionException.class, () -> timeline.loadOlder("!c").get());
        assertEquals(I18n.t("thread.olderFailed", "no connection"), java.util.Objects.requireNonNull(e.getCause()).getMessage());
        assertTrue(timeline.older("!c").shown(), "the button is there to try again");
    }

    private void pin(int... ns) {
        PinnedMessages pins = PinnedMessages.get();
        for (int n : ns) pins.pin(pins.keyFor(chat), PagedService.message("!c", n));
    }

    @Test
    void severalPinsSayWhichAndTheBarGoesFromOneToTheNext() throws Exception {
        svc.start("!c", 30, 0);
        assertNull(timeline.pins("!c"), "none pinned: no bar");
        pin(1003, 1007);
        PinsView first = timeline.pins("!c");
        assertEquals(I18n.t("pinned.count", 1, 2), java.util.Objects.requireNonNull(first).count());
        assertEquals("Ana: mensaje 1007", first.preview(), "the newest pin first");
        assertEquals(I18n.t("pinned.goTo", "Ana: mensaje 1007"), first.goA11y());
        assertEquals("$1007", timeline.goToPin("!c").get());
        assertEquals(I18n.t("pinned.count", 2, 2), java.util.Objects.requireNonNull(timeline.pins("!c")).count(), "on to the next");
        assertEquals("$1003", timeline.goToPin("!c").get());
        assertEquals(I18n.t("pinned.count", 1, 2), java.util.Objects.requireNonNull(timeline.pins("!c")).count(), "and round again");
        timeline.unpin("!c");
        PinsView alone = timeline.pins("!c");
        assertEquals("", alone.count(), "one alone says no count");
        assertEquals("Ana: mensaje 1003", alone.preview());
        assertFalse(told.isEmpty(), "a pin's change is told");
    }

    @Test
    void eachWindowShowsItsOwnPin() throws Exception {
        svc.start("!c", 30, 0);
        pin(1003, 1007);
        timeline.goToPin("!c").get();
        assertEquals(I18n.t("pinned.count", 1, 2), java.util.Objects.requireNonNull(views.timeline("other").pins("!c")).count());
    }

    @Test
    void aPinFromLongAgoIsFoundLoadingTheHistoryPageByPage() throws Exception {
        svc.start("!c", 30, 3);
        pin(975);
        assertEquals("$975", timeline.goToPin("!c").get());
        assertEquals(3, svc.loads.get(), "three pages back");
    }

    @Test
    void aPinWhoseMessageIsGoneIsSaidOnceTheStartComes() throws Exception {
        svc.start("!c", 30, 1);
        PinnedMessages pins = PinnedMessages.get();
        Message lost = PagedService.message("!c", 1);
        pins.pin(pins.keyFor(chat), lost);
        ExecutionException e = assertThrows(ExecutionException.class, () -> timeline.goToPin("!c").get());
        assertEquals(I18n.t("pinned.gone"), java.util.Objects.requireNonNull(e.getCause()).getMessage());
    }

    @Test
    void aWindowGoneHearsNothingMore() throws Exception {
        svc.start("!c", 30, 0);
        views.place("w"); // the window was there
        views.openChats().gone("w");
        pin(1001);
        assertTrue(told.isEmpty());
    }

    /** -Dunichat.overlay=sendNote: the core marks my newest message, never a window its copy (one over the wire has only that). */
    @Test
    void theSnapshotsSendNoteIsTheCoresMessageAndTheWindowsAreTold() {
        svc.start("!c", 3, 0);
        Message mine = new Message("$mine", "!c", "@me", "Yo", true, NOW);
        java.util.Objects.requireNonNull(svc.messages.get("!c")).add(mine);
        told.clear();
        views.demos().sendNote("!c", true);
        assertEquals(app.unichat.model.MessageStatus.FAILED, mine.status());
        assertEquals(I18n.t("send.failedNoConnection", Network.TELEGRAM.displayName()), mine.sendNote());
        assertTrue(told.contains("!c"), "the windows draw it again");
        views.demos().sendNote("!c", false);
        assertEquals(app.unichat.model.MessageStatus.SENDING, mine.status());
        assertEquals(I18n.t("send.waitingForConnection"), mine.sendNote());
    }
}
