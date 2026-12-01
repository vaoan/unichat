package app.unichat.autosave;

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

    private String copy() throws IOException {
        return Files.readString(dir.resolve("out").resolve(TextCopy.name(chat)), StandardCharsets.UTF_8);
    }

    @Test
    void whatWasSaidIsTakenTheMomentItArrivesSoItsDeletionLaterDoesntLoseIt() throws Exception {
        svc.setAutoSave(chat.id(), EnumSet.of(SaveKind.TEXTS)).get();
        CountDownLatch busy = new CountDownLatch(1);
        keeping.afterPending(() -> {
            try {
                busy.await(); // the thread busy with something else as the message arrives
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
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
        timeline.add(m);
        keeping.changed(chat.id());
        timeline.add(said("$2", "¿cómo vas?"));
        keeping.changed(chat.id());
        settled();
        assertEquals(1, written.get(), "once for both: a busy chat doesn't send its month's file at every message");
        keeping.said(m).get();
        assertEquals(1, fetched.get());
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
}
