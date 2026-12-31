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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Forwarding, deleting for everyone and a capture's files, as the core runs them for a window. */
class ForwardsTest {
    /** The demo, telling what was forwarded and deleted; deletes of {@code refuse} fail. */
    static final class Told extends ScriptedChatService {
        final List<String> forwarded = new CopyOnWriteArrayList<>();
        final List<String> deleted = new CopyOnWriteArrayList<>();
        volatile String refuse = "";
        /** A forward into it fails; one into {@link #hang} waits for {@link #going}. */
        volatile String failTo = "";
        volatile String hang = "";
        final CompletableFuture<Void> going = new CompletableFuture<>();

        @Override public CompletableFuture<Void> forward(String chatId, Message message, boolean gifs) {
            forwarded.add(chatId + ":" + message.id());
            if (chatId.equals(failTo)) return CompletableFuture.failedFuture(new java.io.IOException("refused"));
            if (chatId.equals(hang)) return going;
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

    /** Each chat to send to brings its picture, its badge as the preference says: drawing the forward's list asks the core nothing. */
    @Test
    void eachChatComesWithItsPicture() {
        app.unichat.api.Preferences before = app.unichat.api.Core.preferences();
        app.unichat.api.MemoryPreferences p = new app.unichat.api.MemoryPreferences();
        app.unichat.api.Core.use(p);
        try {
            Forwards.Target t = forwards.targets("").getFirst();
            Chat c = app.unichat.Present.of(svc.chat(t.chatId()));
            assertEquals(app.unichat.api.ChatList.Picture.of(c.title(), c.id(), c.avatarUrl(), c.network(), true), t.picture());
            p.setShowNetworkBadges(false);
            assertNull(forwards.targets("").getFirst().picture().network(), "no badge once they're off");
        } finally {
            app.unichat.api.Core.use(before);
        }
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

    /** A quote is cut between whole characters: an emoji with its skin tone at the cut is never split from it. */
    @Test
    void aQuoteIsCutBetweenWholeCharacters() {
        Message m = new Message("a", from.id(), "@x:demo", "X", false, java.time.Instant.EPOCH);
        m.setBody("a".repeat(WindowForwards.QUOTE - 1) + "\uD83D\uDC4D\uD83C\uDFFD más");
        assertEquals(I18n.t("delete.preview", "a".repeat(WindowForwards.QUOTE - 1) + "…"), WindowForwards.preview(List.of(m)));
    }

    /** A PNG's first bytes and one more: what the window's pictures are. */
    private static byte[] png() {
        return new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 7};
    }

    @Test
    void aCapturesFilesNeverGoOverOnesThere() throws Exception {
        Files.writeString(dir.resolve(I18n.t("capture.fileName", app.unichat.model.FileNames.folder(from.title()),
                java.time.LocalDate.now(java.time.ZoneId.systemDefault())) + ".png"), "mine");
        List<Path> written = forwards.saveCapture(from.id(), List.of(png()), dir).get();
        assertEquals(1, written.size());
        assertTrue(written.getFirst().startsWith(dir));
        try (var listed = Files.list(dir)) {
            assertEquals(2, listed.count(), "the one there stays");
        }
    }

    @Test
    void whatIsntAPngIsNeverWrittenAsACapture() throws Exception {
        var refused = forwards.captureFiles(from.id(), List.of("#!/bin/sh".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        var e = assertThrows(java.util.concurrent.ExecutionException.class, refused::get);
        assertEquals(I18n.t("capture.notPictures"), app.unichat.Present.of(e.getCause()).getMessage(), "what isn't a PNG is never written");
        assertThrows(java.util.concurrent.ExecutionException.class, () -> forwards.saveCapture(from.id(), List.of(new byte[] {7}), dir).get());
        try (var listed = Files.list(dir)) {
            assertEquals(0, listed.count());
        }
    }

    @Test
    void aForwardNeverGoesToABridgesBotChat() throws Exception {
        to.setBridgeBot(true); // every message there runs as a command
        forwards.forward(from.id(), texts, List.of(to.id()), List.of());
        assertTrue(svc.forwarded.isEmpty(), svc.forwarded.toString());
        forwards.sendCapture(from.id(), List.of(png()), true, List.of(to.id())).get();
        assertEquals(List.of(I18n.n("capture.sending", 0)), toasts, "nothing went to the bot");
    }

    @Test
    void aFileThatFailedSaysNoPath() {
        String said = FileFailures.said(new java.util.concurrent.CompletionException(
                new java.nio.file.AccessDeniedException("/Users/someone/secret/folder/a.png")));
        assertEquals(I18n.t("composer.fileFailed"), said);
        assertEquals(I18n.t("composer.fileFailed"), FileFailures.unnamed(new java.nio.file.NoSuchFileException("/Users/someone/x")).getMessage());
        assertEquals("no", FileFailures.said(new IllegalStateException("no")), "any other error says its own");
        assertEquals("offline", FileFailures.said(new java.util.concurrent.CompletionException(new java.io.IOException("offline"))),
                "a network's error names no file: said as it is");
    }

    @Test
    void aForwardWhereSomeFailedStaysUntilClosed() {
        svc.failTo = to.id();
        forwards.forward(from.id(), texts, List.of(to.id()), List.of());
        later.runDue(ForwardJobs.DONE_SHOWN_MS * 2);
        Forwards.Going g = forwards.going();
        assertTrue(g.shown(), "it stays: the person sees what failed");
        assertEquals("error", g.icon());
        forwards.closeGoing();
        assertFalse(forwards.going().shown());
    }

    @Test
    void aNewerForwardTakesTheBarAndTheOneBeforesTimerLeavesIt() {
        Chat third = app.unichat.Present.of(svc.chat(forwards.targets("").stream().map(Forwards.Target::chatId)
                .filter(id -> !id.equals(from.id()) && !id.equals(to.id())).findFirst().orElseThrow()));
        forwards.forward(from.id(), texts, List.of(to.id()), List.of());
        later.runDue(ForwardJobs.DONE_SHOWN_MS - 2_000);
        forwards.forward(from.id(), texts, List.of(third.id()), List.of());
        later.runDue(2_000); // the first's 5 s are over
        assertTrue(forwards.going().shown(), "the newer one's bar stays its 5 s");
        assertEquals(I18n.t("forwardBar.done", 2, ForwardNote.shown(third.title())), forwards.going().what());
        later.runDue(ForwardJobs.DONE_SHOWN_MS);
        assertFalse(forwards.going().shown());
    }

    @Test
    void stoppingAForwardLetsTheOneGoingEndAndSendsNoMore() {
        svc.hang = to.id();
        forwards.forward(from.id(), texts, List.of(to.id()), List.of());
        assertTrue(forwards.going().stoppable());
        forwards.stopGoing();
        assertEquals(I18n.t("forwardBar.stopping", ForwardNote.shown(to.title())), forwards.going().what());
        svc.going.complete(null); // the one going ends
        assertFalse(forwards.going().stoppable());
        assertEquals(List.of(to.id() + ":" + texts.getFirst()), svc.forwarded, "the second never went");
    }

    @Test
    void aCapturesFooterIsDatedInTheZoneGiven() {
        java.time.Instant at = java.time.Instant.parse("2026-10-26T03:04:05Z");
        String before = I18n.locale().getLanguage();
        try {
            I18n.use("en");
            assertEquals("Captured with Unichat · 25 Oct 2026, 22:04", WindowForwards.footer(at, java.time.ZoneId.of("America/Bogota")),
                    "Bogotá's day and hour");
        } finally {
            I18n.use(before);
        }
    }
}
