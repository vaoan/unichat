package app.unichat.service.compose;

import app.unichat.api.MessageBox;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
import app.unichat.model.RoomFeatures;
import app.unichat.service.ScriptedChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The message box as the core runs it for one window: its mode and banner, typing, sending, editing and its keys. */
class MessageBoxTest {
    /** The demo, telling what the box told it. */
    static final class Told extends ScriptedChatService {
        final List<String> typing = new CopyOnWriteArrayList<>();
        final List<String> sent = new CopyOnWriteArrayList<>();
        volatile boolean failSends;

        @Override public void sendTyping(String chatId, boolean on) {
            typing.add(chatId + ":" + on);
        }

        @Override public CompletableFuture<Void> sendText(String chatId, String text, @Nullable String replyToId) {
            sent.add(chatId + ":" + text + (replyToId == null ? "" : "↩" + replyToId));
            return failSends ? CompletableFuture.failedFuture(new java.io.IOException("offline")) : super.sendText(chatId, text, replyToId);
        }

        @Override public CompletableFuture<Void> editMessage(String chatId, String messageId, String newText) {
            sent.add(chatId + ":edit " + messageId + "=" + newText);
            return super.editMessage(chatId, messageId, newText);
        }
    }

    private final Told svc = new Told();
    private final ManualLater later = new ManualLater();
    private final WindowStates states = WindowStates.inMemory();
    private final WindowViews views = WindowViews.start(svc, states, later, Clock.systemUTC());
    private final MessageBox box = views.composing().box("w");
    private final List<String> toasts = new CopyOnWriteArrayList<>();
    private String chat;
    private String other;

    @BeforeEach
    void setUp() {
        views.bars("w").onToast(t -> toasts.add(t.text()));
        List<Chat> chats = svc.chats();
        chat = chats.get(0).id();
        other = chats.get(1).id();
    }

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        svc.stop();
    }

    private Message mine(String text) throws InterruptedException, java.util.concurrent.ExecutionException {
        svc.sendText(chat, text, null).get();
        svc.sent.clear();
        Message m = svc.messages(chat).getLast();
        svc.rewrite(chat, m.id(), x -> x.setStatus(MessageStatus.SENT)); // the server has it, as the demo says 300 ms on
        return svc.messages(chat).getLast();
    }

    private Message theirs() {
        List<Message> all = svc.messages(chat);
        for (int i = all.size() - 1; i >= 0; i--) if (!all.get(i).outgoing()) return all.get(i);
        throw new AssertionError("the demo chat has someone else's message");
    }

    @Test
    void typingIsToldOnceAndStopsFourSecondsAfter() {
        box.typed(chat, "h");
        box.typed(chat, "ho");
        assertEquals(List.of(chat + ":true"), svc.typing);
        later.runDue(Box.TYPING_MS - 1);
        assertEquals(1, svc.typing.size(), "the last change starts the 4 s again");
        later.runDue(Box.TYPING_MS);
        assertEquals(List.of(chat + ":true", chat + ":false"), svc.typing);
        box.typed(chat, "hol");
        box.typed(chat, "");
        assertEquals(chat + ":false", svc.typing.getLast(), "an emptied box stops typing");
    }

    @Test
    void changingChatStopsTypingWhereItWasTyped() {
        box.typed(chat, "hola");
        states.of("w").open(other);
        assertEquals(List.of(chat + ":true", chat + ":false"), svc.typing);
        box.typed(other, "x");
        assertEquals(other + ":true", svc.typing.getLast());
        states.gone("w");
        assertEquals(other + ":false", svc.typing.getLast(), "a window gone stops what it typed");
    }

    @Test
    void aReplyAndAnEditSayWhatTheyAre() throws Exception {
        Message m = theirs();
        box.reply(chat, m.id());
        MessageBox.BoxView v = box.view(chat);
        assertEquals(MessageBox.Mode.REPLY, v.mode());
        assertEquals(I18n.t("composer.replying", m.senderName()), v.bannerTitle());
        assertEquals(m.preview(), v.bannerText());
        assertEquals(MessageBox.Mode.NONE, box.view(other).mode(), "the mode is the chat's it was asked in");
        Message mineNow = mine("primero");
        assertEquals("primero", box.edit(chat, mineNow.id()));
        assertEquals(I18n.t("composer.editing"), box.view(chat).bannerTitle());
        assertTrue(box.cancelMode(chat), "an edit cancelled empties the box");
        assertEquals(MessageBox.Mode.NONE, box.view(chat).mode());
        assertEquals("", box.edit(chat, m.id()), "someone else's message isn't mine to edit");
    }

    @Test
    void sendingSendsOrEditsAndLeavesTheMode() throws Exception {
        Message m = theirs();
        box.reply(chat, m.id());
        box.send(chat, "  claro  ").get();
        assertEquals(List.of(chat + ":claro↩" + m.id()), svc.sent);
        assertEquals(MessageBox.Mode.NONE, box.view(chat).mode());
        Message mineNow = mine("igual");
        box.edit(chat, mineNow.id());
        box.send(chat, "igual").get();
        assertEquals(List.of(chat + ":edit " + mineNow.id() + "=igual"), svc.sent, "an unchanged edit is sent all the same");
        box.send(chat, "   ").get();
        assertEquals(1, svc.sent.size(), "nothing goes for blank text");
    }

    @Test
    void upEditsMyLastTextOnTheServerOnly() throws Exception {
        Message last = mine("el último");
        assertEquals("el último", box.editLast(chat));
        assertEquals(MessageBox.Mode.EDIT, box.view(chat).mode());
        box.cancelMode(chat);
        svc.rewrite(chat, last.id(), x -> x.setStatus(MessageStatus.SENDING));
        assertNull(box.editLast(chat), "one still going can only be deleted");
    }

    @Test
    void upAndEditTakeOnlyWhatTheMessagesMenuWouldEdit() throws Exception {
        Message last = mine("ya no se puede");
        app.unichat.Present.of(svc.chat(chat)).setFeatures(RoomFeatures.parse(
                new com.fasterxml.jackson.databind.ObjectMapper().readTree("{\"edit\":0}")));
        assertNull(box.editLast(chat), "the network doesn't let it be edited");
        assertEquals("", box.edit(chat, last.id()));
        assertEquals(MessageBox.Mode.NONE, box.view(chat).mode());
    }

    @Test
    void enterFollowsTheSetting() {
        app.unichat.api.Core.preferences().setSendOnEnter(true);
        try {
            List<MessageBox.Key> keys = box.view(chat).keys();
            assertTrue(keys.contains(new MessageBox.Key("Enter", "send")));
            assertTrue(keys.contains(new MessageBox.Key("Shift+Enter", "newline")));
            assertTrue(keys.contains(new MessageBox.Key("Up", "editLastWhenEmpty")));
            assertTrue(keys.contains(new MessageBox.Key("Shortcut+Shift+Enter", "newline")), "Shift breaks the line, ⌘ too");
            app.unichat.api.Core.preferences().setSendOnEnter(false);
            keys = box.view(chat).keys();
            assertFalse(keys.stream().anyMatch(k -> k.combo().equals("Enter")), "a plain Enter is the box's own new line");
            assertTrue(keys.contains(new MessageBox.Key("Shortcut+Enter", "send")));
            assertTrue(keys.contains(new MessageBox.Key("Shortcut+Shift+Enter", "send")), "⌘ with anything sends (review)");
            assertTrue(keys.contains(new MessageBox.Key("Shortcut+Alt+Enter", "send")));
        } finally {
            app.unichat.api.Core.preferences().setSendOnEnter(true);
        }
    }

    @Test
    void theMicIsOfferedOnlyInAChatThatTakesVoiceAndNotWhileEditing() throws Exception {
        app.unichat.Present.of(svc.chat(chat)).setFeatures(RoomFeatures.UNKNOWN);
        assertTrue(box.view(chat).micWhenEmpty());
        box.edit(chat, mine("x").id());
        assertFalse(box.view(chat).micWhenEmpty(), "an edit sends text");
        box.cancelMode(chat);
        app.unichat.Present.of(svc.chat(chat)).setFeatures(RoomFeatures.parse(new com.fasterxml.jackson.databind.ObjectMapper().readTree("{\"edit\":2}")));
        assertFalse(box.view(chat).micWhenEmpty());
        assertFalse(box.view(null).micWhenEmpty());
    }

    @Test
    void aFailedSendIsThisWindowsToast() throws Exception {
        svc.failSends = true;
        box.send(chat, "hola").get();
        assertEquals(List.of(I18n.t("composer.sendFailed", "offline")), toasts);
    }
}
