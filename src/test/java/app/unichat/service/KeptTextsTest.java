package app.unichat.service;

import app.unichat.api.Computer;
import app.unichat.api.Timeline;
import app.unichat.api.Timeline.KeptHeaderRow;
import app.unichat.api.Timeline.KeptRow;
import app.unichat.model.KeptLine;
import app.unichat.model.Message;
import app.unichat.model.Network;
import app.unichat.model.SavedText;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The older texts the person's computers kept, above a chat at its start, as the core gives every window
 * ({@link Timeline#rows}): when they're asked, what shows (only this computer's and those the vault names), cut to a
 * size, and each window told when they come or the vault changes.
 */
class KeptTextsTest {
    private static final Instant NOW = Instant.parse("2026-12-26T10:00:00Z");
    private static final String OTHER = "0b6a3f3e-0d1c-4c0e-9a51-6f2d7c1e2b44";

    private final MessageMenusTest.TimelineService svc = new MessageMenusTest.TimelineService();
    private final FakeCloud cloud = new FakeCloud();
    /** Each question asked of the kept texts, before when. */
    private final List<Instant> asked = new CopyOnWriteArrayList<>();
    /** The answer to each question from now. */
    private final java.util.concurrent.atomic.AtomicReference<CompletableFuture<List<KeptLine>>> answer =
            new java.util.concurrent.atomic.AtomicReference<>(CompletableFuture.completedFuture(List.of()));
    private final List<Runnable> arrivals = new CopyOnWriteArrayList<>();
    /** The chats the window was told changed. */
    private final List<String> told = new CopyOnWriteArrayList<>();
    @SuppressWarnings("NullAway.Init") // the @BeforeEach starts them
    private WindowViews views;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach starts it
    private Timeline timeline;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it
    private Runnable savingBack;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach makes it
    private Saving saving;
    private Instant first = NOW;

    @BeforeEach
    void start() {
        saving = (Saving) java.lang.reflect.Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(), new Class<?>[] {Saving.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "olderThan" -> {
                        asked.add((Instant) args[1]);
                        yield answer.get();
                    }
                    case "addArrivalListener" -> {
                        arrivals.add((Runnable) args[0]);
                        yield null;
                    }
                    case "removeArrivalListener" -> {
                        arrivals.remove(args[0]);
                        yield null;
                    }
                    default -> method.invoke(Saving.NONE, args);
                });
        savingBack = Savings.answer(svc, saving);
        views = WindowViews.start(svc, WindowStates.inMemory(), new ManualLater(), Clock.fixed(NOW, ZoneOffset.UTC));
        cloud.computers = List.of(new Computer(OTHER, "Portátil", NOW, List.of()));
        views.useSession(new FakeSession(cloud));
        timeline = views.timeline("w");
        timeline.onChanged(told::add);
        svc.put(ListedService.chat("!c", Network.WHATSAPP, "Ana", NOW));
        first = NOW.minusSeconds(3_600);
        svc.say("!c", new Message("$m1", "!c", "@ana", "Ana", false, first), new Message("$m2", "!c", "@ana", "Ana", false, first.plusSeconds(60)));
    }

    @AfterEach
    void stop() {
        timeline.onChanged(null);
        WindowViews.forget(svc);
        savingBack.run();
    }

    private static KeptLine line(String id, String fromId, Instant at, @Nullable String machine) {
        return new KeptLine(new SavedText(id, "!c", at, at, "Andrés", fromId, false, "texto " + id, false), machine);
    }

    private List<Timeline.Row> kept() {
        return timeline.rows("!c").stream().filter(r -> r instanceof KeptRow || r instanceof KeptHeaderRow).toList();
    }

    @Test
    void theyGoAboveTheMessagesGroupedAndSaidFromTheOtherComputer() {
        Instant old = first.minusSeconds(86_400L * 30);
        answer.set(CompletableFuture.completedFuture(List.of(line("$1", "@a", old, OTHER), line("$2", "@a", old.plusSeconds(60), OTHER),
                line("$3", "@b", old.plusSeconds(120), OTHER))));
        var _ = timeline.rows("!c");
        assertEquals(List.of(first), asked, "asked for what was said before the chat's first message here");
        assertEquals(List.of("!c"), told, "the window told once they came");
        List<Timeline.Row> rows = timeline.rows("!c");
        assertEquals(List.of(first), asked, "asked once");
        String title = I18n.t("kept.titleFrom", "Portátil");
        assertEquals(new KeptHeaderRow(3, title, I18n.t("kept.hint"), title + ", " + I18n.n("kept.count", 3) + ". " + I18n.t("kept.hint")),
                rows.getFirst(), "the header first, naming the computer as the vault does");
        KeptRow one = (KeptRow) rows.get(1);
        ZoneId utc = ZoneOffset.UTC;
        String day = Formats.daySeparator(old, NOW, utc);
        assertEquals(new KeptRow("$1", "Portátil", "Andrés · " + day, "texto $1", Formats.time(old, utc), false,
                I18n.t("kept.row", "Portátil", "Andrés", day + " " + Formats.time(old, utc), "texto $1"), true, false), one);
        assertTrue(!((KeptRow) rows.get(2)).first() && ((KeptRow) rows.get(2)).last(), "grouped by sender, as messages are");
        assertTrue(((KeptRow) rows.get(3)).first() && ((KeptRow) rows.get(3)).last());
        assertInstanceOf(Timeline.DayRow.class, rows.get(4), "then the chat's own first day");
        assertEquals(2, rows.stream().filter(r -> r instanceof Timeline.MessageRow).count(), "the messages only as message rows");
    }

    @Test
    void theHeaderNamesAComputerOnlyWhenAllCameFromIt() {
        Instant old = first.minusSeconds(86_400);
        answer.set(CompletableFuture.completedFuture(List.of(line("$1", "@a", old, OTHER), line("$2", "@a", old, null))));
        var _ = timeline.rows("!c");
        assertEquals(I18n.t("kept.title"), ((KeptHeaderRow) kept().getFirst()).title(), "from several");
        assertEquals(I18n.t("kept.here"), ((KeptRow) kept().get(2)).computer(), "this computer's own, said so");
    }

    @Test
    void nothingIsAskedWhileTheChatHasOlderHistoryHereNorWithoutACloud() {
        svc.say("!c");
        views.useSession(new FakeSession());
        answer.set(CompletableFuture.completedFuture(List.of(line("$1", "@a", first.minusSeconds(60), null))));
        assertEquals(List.of(), kept(), "no cloud: nothing kept elsewhere");
        assertTrue(asked.isEmpty());
        MessageMenusTest.TimelineService older = new MessageMenusTest.TimelineService() {
            @Override public boolean hasOlder(String chatId) { return true; }
        };
        older.put(ListedService.chat("!c", Network.WHATSAPP, "Ana", NOW));
        Runnable back = Savings.answer(older, Savings.of(svc));
        try {
            WindowViews v = WindowViews.start(older, WindowStates.inMemory(), new ManualLater(), Clock.fixed(NOW, ZoneOffset.UTC));
            v.useSession(new FakeSession(cloud));
            assertTrue(v.timeline("w").rows("!c").isEmpty(), "\"Load older messages\" goes first");
            assertTrue(asked.isEmpty(), "nothing asked: what loading brings would show twice");
            WindowViews.forget(older);
        } finally {
            back.run();
        }
    }

    /** Anyone who can write the texts folder can plant one there: a computer the vault doesn't name shows nothing. */
    @Test
    void aComputerTheVaultDoesntNameIsNeverShown() {
        Instant old = first.minusSeconds(86_400);
        answer.set(CompletableFuture.completedFuture(List.of(line("$planted", "@me", old, "f00dfeed-0000-4000-8000-000000000000"),
                line("$here", "@a", old.plusSeconds(60), null))));
        var _ = timeline.rows("!c");
        assertEquals(List.of("$here"), kept().stream().filter(r -> r instanceof KeptRow).map(r -> ((KeptRow) r).id()).toList(), "only this computer's own");
        assertEquals(1, ((KeptHeaderRow) kept().getFirst()).count(), "the header counts what shows");
    }

    @Test
    void onlyWhatWasSaidBeforeTheOldestMessageShows() {
        answer.set(CompletableFuture.completedFuture(List.of(line("$old", "@a", first.minusSeconds(60), null), line("$same", "@a", first, null))));
        var _ = timeline.rows("!c");
        assertEquals(List.of("$old"), kept().stream().filter(r -> r instanceof KeptRow).map(r -> ((KeptRow) r).id()).toList());
    }

    @Test
    void aStrangersLongTextAndNameAreCutBetweenWholeCharacters() {
        Instant old = first.minusSeconds(60);
        String text = "a".repeat(KeptTexts.MAX_TEXT - 1) + "😀" + "b";
        answer.set(CompletableFuture.completedFuture(List.of(new KeptLine(new SavedText("$k", "!c", old, old, "Andrés".repeat(1_000) + "\nFalsa",
                "@a", false, text, false), null))));
        var _ = timeline.rows("!c");
        KeptRow row = (KeptRow) kept().get(1);
        assertEquals("a".repeat(KeptTexts.MAX_TEXT - 1) + "…", row.text(), "the emoji that didn't fit goes whole");
        assertTrue(row.a11y().endsWith("a…") && row.a11y().length() < KeptTexts.MAX_TEXT + 300, "read out cut too");
        String sender = row.heading().substring(0, row.heading().indexOf(" · "));
        assertTrue(sender.length() <= KeptTexts.MAX_NAME + 1 && sender.endsWith("…"), sender.length() + " characters");
        assertFalse(row.heading().contains("\n"), "on one line");
    }

    @Test
    void aReadThatFailedShowsNothingAndIsAskedAgainAtTheNextLook() {
        answer.set(CompletableFuture.failedFuture(new java.io.IOException("disk gone (test)")));
        assertEquals(List.of(), kept());
        assertTrue(told.isEmpty(), "nothing changed: nobody told");
        answer.set(CompletableFuture.completedFuture(List.of(line("$1", "@a", first.minusSeconds(60), null))));
        var _ = timeline.rows("!c");
        assertEquals(2, asked.size(), "asked again");
        assertEquals(2, kept().size());
    }

    @Test
    void anAnswerToAnEarlierQuestionIsLeftForTheNewOne() {
        CompletableFuture<List<KeptLine>> late = new CompletableFuture<>();
        answer.set(late);
        var _ = timeline.rows("!c");
        answer.set(CompletableFuture.completedFuture(List.of()));
        svc.say("!c", new Message("$m0", "!c", "@ana", "Ana", false, first.minusSeconds(600))); // an older message came
        var _ = timeline.rows("!c");
        late.complete(List.of(line("$1", "@a", first.minusSeconds(60), null)));
        assertEquals(List.of(), kept(), "what came for the old question isn't shown");
    }

    @Test
    void textsThatArriveFromTheCloudAreAskedAgainAndTheWindowTold() {
        var _ = timeline.rows("!c");
        assertEquals(1, arrivals.size(), "arrivals heard while a window listens");
        told.clear();
        answer.set(CompletableFuture.completedFuture(List.of(line("$1", "@a", first.minusSeconds(60), OTHER))));
        arrivals.getFirst().run(); // as auto-save tells it, from the cloud's thread
        assertEquals(List.of("!c"), told);
        assertEquals(2, kept().size(), "what arrived shows");
        timeline.onChanged(null);
        assertTrue(arrivals.isEmpty(), "nobody listening: nothing heard");
    }

    /** What saves is set with the session (the app's wiring): the one set after a window listens is heard once the session comes. */
    @Test
    void whatASessionSavesIsHeardWhenItComes() {
        assertEquals(1, arrivals.size());
        savingBack.run();
        views.useSession(new FakeSession(cloud));
        assertTrue(arrivals.isEmpty(), "what saved before isn't heard any more");
        savingBack = Savings.answer(svc, saving);
        views.useSession(new FakeSession(cloud));
        assertEquals(1, arrivals.size(), "what saves now is");
    }

    @Test
    void aVaultThatLocksTakesTheOtherComputersTextsAwayAndSaysSo() {
        answer.set(CompletableFuture.completedFuture(List.of(line("$1", "@a", first.minusSeconds(60), OTHER))));
        var _ = timeline.rows("!c");
        assertEquals(2, kept().size());
        assertEquals(1, cloud.listening(), "the vault heard while a window listens");
        told.clear();
        cloud.computers = List.of(); // locked: it names no computer
        cloud.status(cloud.status());
        assertEquals(List.of("!c"), told, "the window told at once");
        assertEquals(List.of(), kept(), "gone");
        views.useSession(null);
        assertEquals(0, cloud.listening(), "the session gone: its cloud isn't heard");
    }
}
