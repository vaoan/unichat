package app.unichat.service;

import app.unichat.api.Notice;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.support.I18n;

/** What a notice and the computer's voice say, in the person's language: the same for every window and the system. */
public final class NoticeTexts {
    private NoticeTexts() {}

    /** A message's notice: who (and where, in a group) as the title, the text or only the network as the body. */
    public static Notice message(Chat chat, Message m, boolean showPreview) {
        String title = chat.group() ? m.senderName() + " · " + chat.title() : chat.title();
        String body = showPreview ? m.preview() : I18n.t("notifier.newMessage", chat.network().displayName());
        return notice(Notice.Kind.MESSAGE, chat.id(), title, body);
    }

    public static Notice reminder(Chat chat) {
        return notice(Notice.Kind.REMINDER, chat.id(), I18n.t("notifier.reminder"), chat.title());
    }

    /** {@code chatId} was read: its notices go. */
    public static Notice cleared(String chatId) {
        return new Notice(Notice.Kind.CLEAR, chatId, "", "", "");
    }

    /** "Mensaje de Laura en Familia, WhatsApp: hola" (only the sender when previews are hidden). */
    public static String spoken(Chat chat, Message m, boolean showPreview) {
        String who = chat.group() ? I18n.t("a11y.senderIn", m.senderName(), chat.title()) : chat.title();
        String head = I18n.t("a11y.messageFrom", who, chat.network().displayName());
        return showPreview ? head + ": " + m.preview() : head;
    }

    /** With the line a window draws it in ("Ana: hola"), when the computer couldn't show it. */
    private static Notice notice(Notice.Kind kind, String chatId, String title, String body) {
        return new Notice(kind, chatId, title, body, I18n.t("notice.inWindow", title, body));
    }

    public static String reminderSpoken(Chat chat) {
        return I18n.t("main.reminderSpoken", chat.title());
    }
}
