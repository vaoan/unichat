package app.unichat.service.compose;

import app.unichat.api.Forwards;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.service.ScriptedChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Forwarding, deleting for everyone and a capture's files, as the core runs them for a window. */
class ForwardsTest {
    /** The demo, telling what was forwarded and deleted; deletes of {@code refuse} fail. */
    static final class Told extends ScriptedChatService {
        final List<String> forwarded = new CopyOnWriteArrayList<>();
        final List<String> deleted = new CopyOnWriteArrayList<>();
        volatile String refuse = "";

        @Override public CompletableFuture<Void> forward(String chatId, Message message, boolean gifs) {
            forwarded.add(chatId + ":" + message.id());
            return CompletableFuture.completedFuture(null);
        }

        @Override public CompletableFuture<Void> deleteMessage(String chatId, String messageId) {
            deleted.add(messageId);
            return messageId.equals(refuse) ? CompletableFuture.failedFuture(new java.io.IOException("no")) : CompletableFuture.completedFuture(null);
        }
    }

    @TempDir Path dir;
    private final Told svc = new Told();
    private final ManualLater later = new ManualLater();
    private final WindowViews views = WindowViews.start(svc, WindowStates.inMemory(), later, Clock.systemUTC(), Runnable::run);
    private final Forwards forwards = views.composing().forwards("w");
    private final List<String> toasts = new CopyOnWriteArrayList<>();
    private Chat from;
    private Chat to;
    private List<String> texts;

    @BeforeEach
    void setUp() {
        svc.noAutoReplies();
        views.bars("w").onToast(t -> toasts.add(t.text()));
        from = svc.chats().get(0);
        to = svc.chats().get(1);
        texts = svc.messages(from.id()).stream().filter(m -> m.type() == MessageType.TEXT).limit(2).map(Message::id).toList();
    }

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        svc.stop();
    }

    @Test
    void theSheetOffersWhatTheCopiesCanSayAndThePreviewSaysIt() {
        Forwards.ForwardSheet sheet = forwards.forwardSheet(from.id(), texts);
        assertEquals(I18n.n("forward.title", 2), sheet.title());
        assertEquals(List.of("who", "where", "when"), sheet.says().stream().map(Forwards.Option::id).toList());
        assertNull(sheet.gifs(), "no GIF that came as a video goes");
        assertEquals(I18n.t("forward.saysNothing"), forwards.preview(from.id(), texts, List.of()));
        Message first = svc.messages(from.id()).stream().filter(m -> m.id().equals(texts.getFirst())).findFirst().orElseThrow();
        assertEquals(I18n.t("forward.willSay", "↪ Forwarded from " + ForwardNote.shown(first.senderName())),
                forwards.preview(from.id(), texts, List.of("who")));
    }

    @Test
    void theChatsAreTheWritableOnesTheSearchFinds() {
        List<Forwards.Target> all = forwards.targets("");
        assertFalse(all.isEmpty());
        Forwards.Target t = all.getFirst();
        Chat c = app.unichat.Present.of(svc.chat(t.chatId()));
        assertEquals(I18n.t("forward.chatChosen", c.title(), c.network().displayName()), t.chosenA11y());
        List<Forwards.Target> found = forwards.targets(to.title());
        assertTrue(found.stream().anyMatch(x -> x.chatId().equals(to.id())), found.toString());
        assertTrue(forwards.targets("zzz-nothing-like-it").isEmpty());
        assertEquals(I18n.t("forward.noneChosen"), forwards.chosen(0));
        assertEquals(I18n.n("forward.chosen", 2), forwards.chosen(2));
    }

    @Test
    void aForwardGoesInOrderAndItsBarGoesFiveSecondsAfterAllWent() throws Exception {
        List<String> told = new CopyOnWriteArrayList<>();
        forwards.onChanged(() -> told.add("changed"));
        forwards.forward(from.id(), texts, List.of(to.id(), "!not-a-chat:x"), List.of());
        assertFalse(forwards.going().stoppable(), "the demo's forwards are done at once: it ended");
        assertEquals(List.of(to.id() + ":" + texts.get(0), to.id() + ":" + texts.get(1)), svc.forwarded, "a chat there isn't is left out");
        Forwards.Going done = forwards.going();
        assertTrue(done.shown());
        assertEquals("check", done.icon());
        assertEquals(I18n.t("forwardBar.done", 2, to.title()), done.what());
        assertFalse(told.isEmpty(), "the window heard it");
        later.runDue(ForwardJobs.DONE_SHOWN_MS - 1);
        assertTrue(forwards.going().shown());
        later.runDue(ForwardJobs.DONE_SHOWN_MS);
        assertFalse(forwards.going().shown(), "all went: it goes by itself");
        assertEquals(views.composing().forwards("other").going(), forwards.going(), "the session's, every window's");
    }

    @Test
    void deletingAsksTwiceAndSaysHowItWent() throws Exception {
        Forwards.Question first = forwards.deleteFirst(from.id(), texts);
        assertEquals(I18n.n("delete.title", 2), first.title());
        List<Message> picked = svc.messages(from.id()).stream().filter(m -> texts.contains(m.id())).toList();
        assertEquals(WindowForwards.preview(picked), first.text());
        assertEquals(I18n.n("delete.sureText", 2, from.title()), forwards.deleteSure(from.id(), texts).text());
        svc.refuse = texts.get(1);
        forwards.delete(from.id(), texts).get();
        assertEquals(texts, svc.deleted, "one at a time, in order");
        assertEquals(List.of(I18n.n("delete.failed", 1)), toasts);
    }

    @Test
    void aQuoteIsCutAtSixtyCharacters() {
        Message long1 = new Message("a", from.id(), "@x:demo", "X", false, java.time.Instant.EPOCH);
        long1.setBody("a".repeat(80));
        assertEquals(I18n.t("delete.preview", "a".repeat(60) + "…"), WindowForwards.preview(List.of(long1)));
    }

    @Test
    void aCapturesFilesNeverGoOverOnesThere() throws Exception {
        Files.writeString(dir.resolve(I18n.t("capture.fileName", app.unichat.model.FileNames.folder(from.title()),
                java.time.LocalDate.now(java.time.ZoneId.systemDefault())) + ".png"), "mine");
        List<Path> written = forwards.captureFiles(from.id(), List.of(new byte[] {7}), dir).get();
        assertEquals(1, written.size());
        assertTrue(written.getFirst().startsWith(dir));
        try (var listed = Files.list(dir)) {
            assertEquals(2, listed.count(), "the one there stays");
        }
    }

}
