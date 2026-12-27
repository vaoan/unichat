package app.unichat.service;

import app.unichat.api.Notice;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What a notice and the voice say: {@link NoticeTexts}. */
class NoticeTextsTest {
    private static Chat chat(String title, Network network) {
        Chat c = new Chat("!x");
        c.setTitle(title);
        c.setNetwork(network);
        return c;
    }

    private static Message message(String body) {
        Message m = new Message("$1", "!x", "@laura", "Laura", false, Instant.parse("2030-01-01T12:00:00Z"));
        m.setType(MessageType.TEXT);
        m.setBody(body);
        return m;
    }

    @Test
    void spokenHidesThePreviewWhenAsked() {
        Chat group = chat("Familia", Network.WHATSAPP);
        group.setGroup(true);
        Message m = message("hola");
        assertEquals("Mensaje de Laura en Familia, WhatsApp: " + m.preview(), NoticeTexts.spoken(group, m, true));
        assertEquals("Mensaje de Laura en Familia, WhatsApp", NoticeTexts.spoken(group, m, false));
        assertEquals("Mensaje de Ana, Telegram", NoticeTexts.spoken(chat("Ana", Network.TELEGRAM), m, false));
    }

    @Test
    void aGroupsNoticeNamesTheSenderAndTheGroup() {
        Chat group = chat("Familia", Network.WHATSAPP);
        group.setGroup(true);
        Notice n = NoticeTexts.message(group, message("hola"), true);
        assertEquals("Laura · Familia", n.title());
        assertEquals("hola", n.body());
        assertEquals("!x", n.chatId());
    }

    @Test
    void withoutPreviewTheBodyNamesOnlyTheNetwork() {
        Notice n = NoticeTexts.message(chat("Ana", Network.TELEGRAM), message("secreto"), false);
        assertEquals(app.unichat.support.I18n.t("notifier.newMessage", "Telegram"), n.body());
    }

    @Test
    void aReminderNamesTheChat() {
        Notice n = NoticeTexts.reminder(chat("Ana", Network.TELEGRAM));
        assertEquals(Notice.Kind.REMINDER, n.kind());
        assertEquals("Ana", n.body());
    }

    @Test
    void aNoticeCarriesTheLineAWindowDrawsItIn() { // every window draws the core's line: none writes "title: body"
        Notice n = NoticeTexts.reminder(chat("Ana", Network.TELEGRAM));
        assertEquals(n.title() + ": Ana", n.line());
        assertEquals("", NoticeTexts.cleared("!a").line(), "a chat read draws nothing");
    }
}
