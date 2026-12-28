package app.unichat.ui;

import app.unichat.support.Formats;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.time.ZoneId;

/** What a screen reader or the voice says for messages (a chat list's rows: the core's, {@code service/RowTexts}). Text only: whatever it depends on arrives as a parameter. */
public final class A11yText {
    private A11yText() { }

    /**
     * A message row. {@code replying}: what the core says of the message it answers ("respondiendo a Ana", {@code
     * Timeline.Reply.a11y}; "" when none or unknown), {@code transcript} its voice note's text if done.
     */
    public static String message(Message m, String replying, @Nullable String transcript, ZoneId zone) {
        StringBuilder sb = new StringBuilder(m.outgoing() ? I18n.t("common.you") : m.senderName());
        sb.append(", ").append(Formats.time(m.timestamp(), zone)).append(": ");
        if (m.type() == MessageType.SYSTEM) return m.body();
        if (!replying.isEmpty()) sb.append(replying).append(". ");
        sb.append(switch (m.type()) {
            case IMAGE -> I18n.t("media.image") + (m.fileName() == null ? "" : " " + m.fileName())
                    + (m.caption() == null ? "" : ". " + m.caption());
            case STICKER -> I18n.t("media.sticker");
            default -> m.preview();
        });
        if (m.htmlText() != null && !m.body().isBlank()) sb.append(". ").append(m.htmlText());
        if (m.edited() && !m.deleted()) sb.append(", ").append(I18n.t("message.edited"));
        if (transcript != null) sb.append(". ").append(I18n.t("a11y.transcript", transcript.isEmpty() ? I18n.t("a11y.noSpeech") : transcript));
        if (!m.reactions().isEmpty()) {
            StringBuilder list = new StringBuilder();
            m.reactions().forEach((emoji, users) -> list.append(m.reactionLabel(emoji)).append(' ').append(users.size()).append(", "));
            list.setLength(list.length() - 2);
            sb.append(". ").append(I18n.t("a11y.reactions", list));
        }
        if (m.outgoing()) sb.append(switch (m.status()) {
            case SENDING -> ". " + I18n.t("a11y.status.sending");
            case SENT -> ". " + I18n.t("a11y.status.sent");
            case DELIVERED -> ". " + I18n.t("a11y.status.delivered");
            case READ -> ". " + I18n.t("a11y.status.read");
            case FAILED -> ". " + I18n.t("a11y.status.failed");
        });
        String note = m.sendNote();
        if (m.outgoing() && note != null) sb.append(". ").append(note);
        return sb.toString();
    }
}
