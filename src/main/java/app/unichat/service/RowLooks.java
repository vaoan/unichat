package app.unichat.service;

import app.unichat.api.Timeline.Look;
import app.unichat.api.Timeline.Quoted;
import app.unichat.api.Timeline.Reply;
import app.unichat.model.Message;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.time.ZoneId;
import java.util.List;
import java.util.regex.Pattern;

/** What's drawn around a message in every window ({@link Look}): its sender, its picture, its quote, "edited", its time, its buttons. Pure, tested. */
final class RowLooks {
    /** A WhatsApp Business button given by its internal name (review_and_pay). */
    private static final Pattern INTERNAL_NAME = Pattern.compile("[a-z][a-z0-9_]*");

    private RowLooks() {}

    /**
     * {@code m}'s look, {@code first}/{@code last} its place in its sender's group, in a {@code group} or a chat of two,
     * with the quote of what it answers ({@code reply}, null for none) and its time in {@code zone}.
     */
    static Look of(Message m, boolean first, boolean last, boolean group, @Nullable Reply reply, ZoneId zone) {
        boolean others = group && !m.outgoing(); // only others' messages in a group say whose they are
        List<String> buttons = m.deleted() ? List.of() : m.buttons().stream().map(RowLooks::buttonLabel).toList();
        return new Look(others && first, Formats.color(m.senderId()), others, others && last, reply,
                m.edited() && !m.deleted() ? I18n.t("message.edited") : "", Formats.time(m.timestamp(), zone), buttons);
    }

    /** The quote of message {@code id}, as much as {@code far} knows of it: who wrote it and what it said, or why it isn't shown. */
    static Reply reply(String id, ThreadRows.Far far) {
        Message r = far.message();
        if (r == null) {
            String why = I18n.t(far.state() == Quoted.LOADING ? "message.loadingOriginal" : "message.notLoaded");
            return new Reply(id, far.state(), I18n.t("message.original"), why, "");
        }
        String who = r.outgoing() ? I18n.t("common.you") : r.senderName();
        String a11y = I18n.t("a11y.replyingTo", r.outgoing() ? I18n.t("a11y.toYou") : r.senderName());
        return new Reply(id, far.state(), who, r.preview(), a11y);
    }

    /** What a business button says: the bridge gives some by their internal name (review_and_pay), shown in words. */
    static String buttonLabel(String raw) {
        if (!INTERNAL_NAME.matcher(raw).matches()) return raw;
        String key = "business.button." + raw;
        String known = I18n.t(key);
        if (!known.equals(key)) return known;
        String words = raw.replace('_', ' ');
        return Character.toUpperCase(words.charAt(0)) + words.substring(1);
    }
}
