package app.unichat.autosave;

import app.unichat.model.KeptLine;

import app.unichat.model.SavedText;

import app.unichat.Present;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.model.SaveKind;
import app.unichat.service.ChatReader;
import app.unichat.service.MockChatService;
import java.io.IOException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.jspecify.annotations.Nullable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextKeepingTest {
    @TempDir
    Path dir;
    private MockChatService svc;
    private Chat chat;
    private final List<Message> timeline = new CopyOnWriteArrayList<>();
    private final List<String> failed = new CopyOnWriteArrayList<>();
    private TextKeeping keeping;

    private ChatReader reader() {
        return new ChatReader() {
            @Override public List<Chat> chats() { return List.of(chat); }
            @Override public @Nullable Chat chat(String id) { return id.equals(chat.id()) ? chat : null; }
            @Override public List<Message> messages(String id) { return new ArrayList<>(timeline); }
            @Override public CompletableFuture<Boolean> loadOlder(String id) { return CompletableFuture.completedFuture(false); }
            @Override public CompletableFuture<@Nullable Message> message(String c, String m) { return CompletableFuture.completedFuture(null); }
        };
    }

    @BeforeEach
    void start() {
        svc = new MockChatService();
        chat = Present.of(svc.chat("!family:demo"));
        SaveFolders.setOwn(chat.id(), dir.resolve("out"));
        keeping = new TextKeeping(svc, reader(), new TextLog(dir.resolve("texts"), Instant::now), Duration.ZERO, Duration.ZERO,
                new AutoSave.Progress() {
                    @Override public void changed(int done, int total) { /* the fake ignores it */ }
                    @Override public void finished(int saved, Chat c) { /* the fake ignores it */ }
                    @Override public void failed(String what, Chat c, @Nullable String messageId, String why) { failed.add(what + ": " + why); }
                });
    }

    @AfterEach
    void stop() throws Exception {
        settled(); // a copy made after the test, into a folder being deleted, failed the cleanup
        SaveFolders.setOwn(chat.id(), null);
        svc.stop();
    }

    private Message said(String id, String body) {
        Message m = new Message(id, chat.id(), "@ana:demo", "Ana", false, Instant.now());
        m.setType(MessageType.TEXT);
        m.setBody(body);
        return m;
    }

    private void settled() throws InterruptedException {
        CountDownLatch done = new CountDownLatch(1);
        keeping.afterPending(done::countDown);
        done.await();
    }

    /** The texts thread busy, for sure, until what's returned is counted down. */
    private CountDownLatch held() throws InterruptedException {
        CountDownLatch holding = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        keeping.afterPending(() -> {
            holding.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        holding.await();
        return release;
    }

    private String copy() throws IOException {
        return Files.readString(dir.resolve("out").resolve(TextCopy.name(chat)), StandardCharsets.UTF_8);
    }

    @Test
    void whatWasSaidIsTakenTheMomentItArrivesSoItsDeletionLaterDoesntLoseIt() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.TEXTS)).get();
        CountDownLatch busy = held(); // the thread busy with something else as the message arrives
        Message m = said("$1", "mañana no puedo");
        timeline.add(m);
        keeping.changed(chat.id());
        m.markDeleted(); // deleted before the thread got to it
        keeping.changed(chat.id());
        busy.countDown();
        settled();
        assertEquals(List.of("mañana no puedo"), keeping.said(m).get().stream().map(SavedText::text).toList());
        assertTrue(copy().contains("  mañana no puedo\n"), copy());
        assertEquals(List.of(), keeping.said(said("$2", "")).get(), "never seen: no copy");
    }

    @Test
    void aChatNeverChosenKeepsWhatBothSidesSay() throws Exception {
        Message theirs = said("$1", "¿vienes?");
        Message mine = new Message("$2", chat.id(), "@me:demo", "Yo", true, Instant.now());
        mine.setType(MessageType.TEXT);
        mine.setBody("voy");
        timeline.add(theirs);
        timeline.add(mine);
        keeping.changed(chat.id());
        settled();
        assertEquals(List.of("¿vienes?"), keeping.said(theirs).get().stream().map(SavedText::text).toList(), "what others say");
        assertEquals(List.of("voy"), keeping.said(mine).get().stream().map(SavedText::text).toList(), "what I say");
    }

    @Test
    void aChatWhoseTextsWereTurnedOffKeepsNothing() throws Exception {
        svc.setAutoSave(chat.id(), false, Set.of()).get();
        svc.setAutoSave(chat.id(), true, Set.of()).get();
        Message mine = new Message("$2", chat.id(), "@me:demo", "Yo", true, Instant.now());
        mine.setType(MessageType.TEXT);
        mine.setBody("voy");
        timeline.add(said("$1", "¿vienes?"));
        timeline.add(mine);
        keeping.changed(chat.id());
        keeping.wroteBefore(chat.id(), "voy", "boy");
        settled();
        assertFalse(Files.exists(dir.resolve("texts")), "nothing written");
    }

    @Test
    void aBridgesBotChatKeepsNothingItsSignInsSecretsAmongIt() throws Exception {
        chat.setBridgeBot(true);
        Message mine = new Message("$2", chat.id(), "@me:demo", "Yo", true, Instant.now());
        mine.setType(MessageType.TEXT);
        mine.setBody("login-token " + "abc" + ".def"); // what a sign-in sends there
        timeline.add(mine);
        keeping.changed(chat.id());
        keeping.wroteBefore(chat.id(), mine.body(), "x");
        chat.setTextKey(PORTABLE);
        keeping.moveKnown();
        settled();
        assertFalse(Files.exists(dir.resolve("texts")), "nothing kept, nothing noted");
        assertFalse(Files.exists(dir.resolve("out")), "no readable copy");
    }

    @Test
    void aChatKeepingItsTextsByDefaultMakesNoReadableCopyInItsFolder() throws Exception {
        Message m = said("$1", "hola");
        timeline.add(m);
        keeping.changed(chat.id());
        settled();
        assertEquals(List.of("hola"), keeping.said(m).get().stream().map(SavedText::text).toList(), "kept");
        assertFalse(Files.exists(dir.resolve("out")), "no folder in Downloads for each of thousands of chats");
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.TEXTS)).get(); // chosen: its copy is made
        timeline.add(said("$2", "¿cómo vas?"));
        keeping.changed(chat.id());
        settled();
        assertTrue(copy().contains("  hola\n"), "chosen, the copy has everything kept");
    }

    @Test
    void noFileIsTouchedForAChatWithNothingToKeep() throws Exception {
        chat.setTextKey(PORTABLE); // its key known, as every bridged chat's is after the first sync
        keeping.moveKnown();
        keeping.changed(chat.id()); // no messages
        settled();
        assertFalse(Files.exists(dir.resolve("texts")), "no folder, no note of moves, no file");
        assertFalse(Files.exists(dir.resolve("out")), "no readable copy");
    }

    @Test
    void onlyAChatThatKeepsItsTextsKeepsThem() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.PHOTOS)).get();
        Message m = said("$1", "hola");
        timeline.add(m);
        keeping.changed(chat.id());
        settled();
        assertEquals(List.of(), keeping.said(m).get());
        assertFalse(Files.exists(dir.resolve("texts")), "nothing written");
    }

    @Test
    void whatIWriteGoesUpAndLookingAsksTheCloudFirst() throws Exception {
        svc.setAutoSave(chat.id(), false, EnumSet.of(SaveKind.TEXTS)).get();
        AtomicInteger written = new AtomicInteger();
        AtomicInteger fetched = new AtomicInteger();
        keeping.setSync(written::incrementAndGet, () -> {
            fetched.incrementAndGet();
            return CompletableFuture.completedFuture(null);
        });
        Message m = said("$1", "hola");
        bothWithinTheSettle(m, said("$2", "¿cómo vas?"));
        assertEquals(1, written.get(), "once for both: a busy chat doesn't send its month's file at every message");
        keeping.said(m).get();
        assertEquals(1, fetched.get());
    }

    /**
     * {@code first} and {@code second} arrive within one settle: the texts thread is held until both are queued. With
     * the tests' zero settle, letting it run between them sent the first alone when it got there before the second
     * (CI: "expected: <1> but was: <2>").
     */
    private void bothWithinTheSettle(Message first, Message second) throws InterruptedException {
        CountDownLatch hold = held(); // nothing below runs before both are queued
        timeline.add(first);
        keeping.changed(chat.id());
        timeline.add(second);
        keeping.changed(chat.id());
        hold.countDown();
        settled();
    }

    @Test
    void twoChangesWithinTheSettleAlwaysGoUpOnce() throws Exception {
        svc.setAutoSave(chat.id(), false, EnumSet.of(SaveKind.TEXTS)).get();
        AtomicInteger written = new AtomicInteger();
        keeping.setSync(written::incrementAndGet, () -> CompletableFuture.completedFuture(null));
        for (int i = 0; i < 100; i++) {
            int before = written.get();
            bothWithinTheSettle(said("$a" + i, "uno " + i), said("$b" + i, "dos " + i));
            assertEquals(before + 1, written.get(), "round " + i);
        }
    }

    @Test
    void aChangeAfterTheSettleGoesUpByItself() throws Exception {
        svc.setAutoSave(chat.id(), false, EnumSet.of(SaveKind.TEXTS)).get();
        AtomicInteger written = new AtomicInteger();
        keeping.setSync(written::incrementAndGet, () -> CompletableFuture.completedFuture(null));
        timeline.add(said("$1", "hola"));
        keeping.changed(chat.id());
        settled(); // the settle ran out and what was kept went up
        timeline.add(said("$2", "¿cómo vas?"));
        keeping.changed(chat.id());
        settled();
        assertEquals(2, written.get(), "the second change came after the first went: it goes too");
    }

    @Test
    void aCloudThatNeverAnswersDoesntKeepTheCopyHereFromShowing() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.TEXTS)).get();
        keeping.setSync(() -> { }, CompletableFuture::new); // asked, and never answering
        Message m = said("$1", "hola");
        timeline.add(m);
        keeping.changed(chat.id());
        assertEquals(List.of("hola"), keeping.said(m).get().stream().map(SavedText::text).toList(), "after the wait, what's here");
    }

    @Test
    void aCloudThatFailsShowsWhatsHere() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.TEXTS)).get();
        keeping.setSync(() -> { }, () -> CompletableFuture.failedFuture(new IOException("sin red")));
        Message m = said("$1", "hola");
        timeline.add(m);
        keeping.changed(chat.id());
        assertEquals(List.of("hola"), keeping.said(m).get().stream().map(SavedText::text).toList());
    }

    @Test
    void theCopyOfWhatChatsSaidIsReadableByItsOwnerAlone() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.TEXTS)).get();
        timeline.add(said("$1", "hola"));
        keeping.changed(chat.id());
        settled();
        Path texts = dir.resolve("texts");
        if (texts.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertEquals("rwx------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(texts)));
        }
    }

    @Test
    void whatIWroteBeforeTheAiCorrectedItIsItsFirstVersion() throws Exception {
        svc.setAutoSave(chat.id(), true, EnumSet.of(SaveKind.TEXTS)).get();
        keeping.wroteBefore(chat.id(), "creo que sí", "creo q sí"); // corrected before it went
        Message m = new Message("$9", chat.id(), "@me:demo", "Yo", true, Instant.now());
        m.setType(MessageType.TEXT);
        m.setBody("creo que sí");
        timeline.add(m);
        keeping.changed(chat.id());
        List<SavedText> versions = keeping.said(m).get();
        assertEquals(List.of("creo q sí", "creo que sí"), versions.stream().map(SavedText::text).toList());
        assertTrue(versions.getFirst().written(), "said to be what was written");
        assertFalse(versions.get(1).written());
        keeping.changed(chat.id());
        assertEquals(2, keeping.said(m).get().size(), "once");
    }

    private Message mine(String id, String body) {
        Message m = new Message(id, chat.id(), "@me:demo", "Yo", true, Instant.now());
        m.setType(MessageType.TEXT);
        m.setBody(body);
        return m;
    }

    @Test
    void anOlderMessageOfMineSayingTheSameNeverGetsWhatWasWritten() throws Exception {
        svc.setAutoSave(chat.id(), true, EnumSet.of(SaveKind.TEXTS)).get();
        Message yesterday = mine("$old", "Vale."); // from the phone
        timeline.add(yesterday);
        keeping.wroteBefore(chat.id(), "Vale.", "vale");
        keeping.changed(chat.id());
        Message now = mine("$new", "Vale.");
        timeline.add(now);
        keeping.changed(chat.id());
        assertEquals(List.of("Vale."), keeping.said(yesterday).get().stream().map(SavedText::text).toList(), "untouched");
        assertEquals(List.of("vale", "Vale."), keeping.said(now).get().stream().map(SavedText::text).toList());
    }

    @Test
    void twoSentAlikeEachGetTheirOwn() throws Exception {
        svc.setAutoSave(chat.id(), true, EnumSet.of(SaveKind.TEXTS)).get();
        keeping.wroteBefore(chat.id(), "Ok.", "ok");
        keeping.wroteBefore(chat.id(), "Ok.", "okk");
        Message a = mine("$a", "Ok.");
        Message b = mine("$b", "Ok.");
        timeline.add(a);
        timeline.add(b);
        keeping.changed(chat.id());
        assertEquals(List.of("ok", "Ok."), keeping.said(a).get().stream().map(SavedText::text).toList());
        assertEquals(List.of("okk", "Ok."), keeping.said(b).get().stream().map(SavedText::text).toList());
    }

    @Test
    void whatWasWrittenIsKeptOnlyWhereMyTextsAre() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.TEXTS)).get(); // theirs only
        svc.setAutoSave(chat.id(), true, Set.of()).get(); // mine turned off
        keeping.wroteBefore(chat.id(), "creo que sí", "creo q sí");
        Message m = new Message("$9", chat.id(), "@me:demo", "Yo", true, Instant.now());
        m.setType(MessageType.TEXT);
        m.setBody("creo que sí");
        timeline.add(m);
        keeping.changed(chat.id());
        assertEquals(List.of(), keeping.said(m).get());
        svc.setAutoSave(chat.id(), true, EnumSet.of(SaveKind.TEXTS)).get(); // turned on later
        keeping.changed(chat.id());
        assertEquals(List.of("creo que sí"), keeping.said(m).get().stream().map(SavedText::text).toList(),
                "nothing written then is attached later");
    }

    @Test
    void whatAnotherComputerKeptReachesTheCopyWhenItArrives() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.TEXTS)).get();
        Path other = Files.createDirectories(dir.resolve("texts/0b6a3f3e-0d1c-4c0e-9a51-6f2d7c1e2b44"));
        Files.writeString(other.resolve(TextLog.key(chat.id()) + " 2026-11.jsonl"),
                Present.of(SavedText.of(said("$0", "lo que vio la laptop"), Instant.now())).json() + "\n", StandardCharsets.UTF_8);
        keeping.arrived(Set.of(TextLog.key(chat.id())));
        settled();
        assertTrue(copy().contains("  lo que vio la laptop\n"), "made again with it");
        assertEquals(List.of(), failed);
    }

    private static final String PORTABLE = "discord:123";

    private Path here(String chatId, String month) {
        return dir.resolve("texts").resolve(TextLog.HERE).resolve(TextLog.key(chatId) + " " + month + ".jsonl");
    }

    private List<String> copies() throws IOException {
        try (var files = Files.list(dir.resolve("out"))) {
            return files.map(app.unichat.support.PathParts::name).filter(n -> !n.startsWith(".")).sorted().toList();
        }
    }

    @Test
    void aChatsOldFilesMoveTheFirstTimeItsPortableKeyIsKnown() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.TEXTS)).get();
        chat.setTextKey(null); // its bridge not heard yet
        Message first = said("$1", "hola");
        timeline.add(first);
        keeping.changed(chat.id());
        settled();
        String month = DateTimeFormatter.ofPattern("yyyy-MM", Locale.ROOT).withZone(ZoneOffset.UTC).format(Instant.now());
        assertTrue(Files.exists(here(chat.id(), month)), "kept under its room id");
        assertEquals(List.of(TextCopy.name(chat)), copies(), "its copy too");
        chat.setTextKey(PORTABLE);
        assertEquals(List.of("hola"), keeping.said(first).get().stream().map(SavedText::text).toList(), "found where it moved");
        settled();
        assertFalse(Files.exists(here(chat.id(), month)), "moved");
        assertEquals(List.of(TextCopy.name(chat)), copies(), "the readable copy took the new name by itself");
        timeline.add(said("$2", "¿cómo vas?"));
        keeping.changed(chat.id());
        settled();
        List<String> lines = Files.readAllLines(here(PORTABLE, month), StandardCharsets.UTF_8);
        assertEquals(List.of("$1", "$2"), lines.stream().map(l -> Present.of(SavedText.parse(l)).id()).toList(),
                "the old ones there, the new one after them");
        assertEquals(List.of("hola"), keeping.said(first).get().stream().map(SavedText::text).toList());
    }

    @Test
    void textsFromAnotherServersRoomOfTheSameChatAreRead() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.TEXTS)).get();
        chat.setTextKey(PORTABLE);
        Path other = Files.createDirectories(dir.resolve("texts/0b6a3f3e-0d1c-4c0e-9a51-6f2d7c1e2b44"));
        Message there = new Message("$0", "!otra:servidor", "@ana:servidor", "Ana", false, Instant.now());
        there.setType(MessageType.TEXT);
        there.setBody("lo que vio el otro computador");
        Files.writeString(other.resolve(TextLog.key(PORTABLE) + " 2026-11.jsonl"),
                Present.of(SavedText.of(there, Instant.now())).json() + "\n", StandardCharsets.UTF_8);
        assertEquals(List.of("lo que vio el otro computador"),
                keeping.said(said("$0", "")).get().stream().map(SavedText::text).toList(), "asked from this computer's room");
    }

    @Test
    void arrivedMatchesThePortableKey() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.TEXTS)).get();
        chat.setTextKey(PORTABLE);
        Path other = Files.createDirectories(dir.resolve("texts/0b6a3f3e-0d1c-4c0e-9a51-6f2d7c1e2b44"));
        Files.writeString(other.resolve(TextLog.key(PORTABLE) + " 2026-11.jsonl"),
                Present.of(SavedText.of(said("$0", "llegó de lejos"), Instant.now())).json() + "\n", StandardCharsets.UTF_8);
        keeping.arrived(Set.of(TextLog.key(chat.id())));
        settled();
        assertFalse(Files.exists(dir.resolve("out").resolve(TextCopy.name(chat))), "the room's key is no longer the chat's");
        keeping.arrived(Set.of(TextLog.key(PORTABLE)));
        settled();
        assertTrue(copy().contains("  llegó de lejos\n"), "made again with it");
    }

    @Test
    void aMoveThatFailsNeverStopsKeeping() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.TEXTS)).get();
        Path old = Files.createDirectories(dir.resolve("texts").resolve(TextLog.HERE)).resolve(TextLog.key(chat.id()) + " 2020-01.jsonl");
        Files.writeString(old, Present.of(SavedText.of(said("$0", "de hace años"), Instant.now())).json() + "\n", StandardCharsets.UTF_8);
        Path blocked = Files.createDirectories(here(PORTABLE, "2020-01")); // where it would go can't take it
        chat.setTextKey(PORTABLE);
        Message m = said("$1", "hola");
        timeline.add(m);
        keeping.changed(chat.id());
        settled();
        assertEquals(List.of("hola"), keeping.said(m).get().stream().map(SavedText::text).toList(), "kept all the same");
        assertEquals(List.of(), failed, "nothing to tell: the texts are kept");
        assertTrue(Files.exists(old), "not moved yet");
        Files.delete(blocked);
        keeping.changed(chat.id());
        settled();
        assertFalse(Files.exists(old), "tried again, and moved");
        assertTrue(Files.exists(here(PORTABLE, "2020-01")));
    }

    @Test
    void aChatWithAKnownKeyMovesAtStartWithoutAMessageAndTheMoveGoesUp() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.TEXTS)).get();
        AtomicInteger written = new AtomicInteger();
        keeping.setSync(written::incrementAndGet, () -> CompletableFuture.completedFuture(null));
        Path old = Files.createDirectories(dir.resolve("texts").resolve(TextLog.HERE)).resolve(TextLog.key(chat.id()) + " 2026-11.jsonl");
        Files.writeString(old, Present.of(SavedText.of(said("$0", "hola"), Instant.now())).json() + "\n", StandardCharsets.UTF_8);
        chat.setTextKey(PORTABLE);
        keeping.moveKnown();
        settled();
        assertFalse(Files.exists(old));
        assertTrue(Files.exists(here(PORTABLE, "2026-11")));
        assertEquals(1, written.get(), "sent under its new name now: the second computer is waiting for it");
        keeping.moveKnown();
        settled();
        assertEquals(1, written.get(), "once");
    }

    @Test
    void whereAChatsTextsAreIsNotedAsTheyreKept() throws Exception {
        chat.setTextKey(PORTABLE);
        timeline.add(said("$1", "hola"));
        keeping.changed(chat.id());
        settled();
        assertTrue(Files.isRegularFile(dir.resolve("texts").resolve(TextLog.MOVED)),
                "with what goes up: a key that changes after a restart still finds them");
    }

    @Test
    void aKeyThatChangesWhileRunningMovesTheFilesOn() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.TEXTS)).get();
        chat.setTextKey("whatsapp:573001");
        Message m = said("$1", "hola");
        timeline.add(m);
        keeping.changed(chat.id());
        settled();
        chat.setTextKey("whatsapp:573001/573009");
        assertEquals(List.of("hola"), keeping.said(m).get().stream().map(SavedText::text).toList(), "found under the new key");
        try (var files = Files.list(dir.resolve("texts").resolve(TextLog.HERE))) {
            assertEquals(List.of(TextLog.key("whatsapp:573001/573009")), files.map(f -> app.unichat.support.PathParts.name(f).substring(0, 12))
                    .distinct().toList());
        }
    }

    private static final String OTHER = "0b6a3f3e-0d1c-4c0e-9a51-6f2d7c1e2b44";

    /** {@code id} said {@code text} at {@code at}, seen {@code seen}, as a line of a file. */
    private String line(String id, Instant at, Instant seen, String text) {
        return new SavedText(id, chat.id(), at, seen, "Ana", "@ana:demo", false, text, false).json() + "\n";
    }

    private void kept(String machine, String text) throws IOException {
        Path folder = Files.createDirectories(dir.resolve("texts").resolve(machine));
        Files.writeString(folder.resolve(TextLog.key(chat.id()) + " 2026-11.jsonl"), text, StandardCharsets.UTF_8,
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
    }

    @Test
    void olderThanGivesWhatWasSaidBeforeAndWhereItCameFrom() throws Exception {
        Instant t1 = Instant.parse("2026-03-01T10:00:00Z");
        Instant t2 = t1.plusSeconds(3600);
        Instant t3 = t2.plusSeconds(3600);
        kept(OTHER, line("$1", t1, t1, "uno") + line("$1", t1, t1.plusSeconds(60), "uno, editado"));
        kept(TextLog.HERE, line("$2", t2, t2, "dos") + line("$3", t3, t3, "tres"));
        List<KeptLine> older = keeping.olderThan(chat, t3).get();
        assertEquals(List.of("uno, editado", "dos"), older.stream().map(l -> l.text().text()).toList(),
                "oldest first, an edited message once with its last version, nothing from t3 on");
        assertEquals(java.util.Arrays.asList(OTHER, null), older.stream().map(KeptLine::machine).toList(),
                "the other computer's named, this one's null");
    }

    @Test
    void theSameMessageKeptOnBothComputersShowsOnce() throws Exception {
        Instant t = Instant.parse("2026-03-01T10:00:00Z");
        kept(OTHER, line("$there", t, t, "hola"));
        kept(TextLog.HERE, line("$here", t, t, "hola")); // each server gives the message an id of its own
        assertEquals(List.of("hola"), keeping.olderThan(chat, t.plusSeconds(60)).get().stream().map(l -> l.text().text()).toList());
    }

    @Test
    void whatWasWrittenBeforeTheAiCorrectedItNeverShowsAsSaid() throws Exception {
        Instant t = Instant.parse("2026-03-01T10:00:00Z");
        kept(OTHER, new SavedText("$1", chat.id(), t, t, "Yo", "@me:demo", true, "ola k ase", true).json() + "\n");
        assertEquals(List.of(), keeping.olderThan(chat, t.plusSeconds(60)).get(), "it never went out");
    }
}
