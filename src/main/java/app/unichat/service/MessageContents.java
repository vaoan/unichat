package app.unichat.service;

import app.unichat.api.MessageTree;
import app.unichat.api.Timeline.Content;
import app.unichat.api.Timeline.Shape;
import app.unichat.model.LinkPreview;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.support.Urls;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** What a message says and how it's drawn ({@link Content}), the same for every window. Pure, tested. */
public final class MessageContents {
    private MessageContents() {}

    /** {@code m}'s content, alone in its chat (nothing of its bridge's follows it). */
    public static Content of(Message m) {
        return of(m, false);
    }

    /**
     * {@code m}'s content; {@code ownMedia}: its bridge sent the video or song it leads to as a message of its own, right
     * after it, which plays there: no player nor card under this one, and its previews get no video.
     */
    public static Content of(Message m, boolean ownMedia) {
        List<MessageTree.Part> words;
        List<String> written;
        String html = m.html();
        if (html != null) {
            MessageTrees.Read read = MessageTrees.read(html); // one parse for both
            words = blocks(m) ? read.parts() : MessageTrees.ofText(said(m));
            written = read.links();
        } else {
            words = MessageTrees.ofText(said(m));
            written = Urls.in(m.body());
        }
        if (m.deleted()) words = List.of();
        Set<String> all = new LinkedHashSet<>(written);
        m.linkPreviews().stream().map(LinkPreview::url).filter(u -> !u.isEmpty()).forEach(all::add);
        List<String> links = List.copyOf(all);
        // A bridge's previews show the pages; an embed (Discord's, said in htmlText) already shows the page, only its video
        // is missing; otherwise the first link gets its card, as Telegram gives one per message.
        boolean under = m.linkPreviews().isEmpty() && !ownMedia;
        boolean players = under && m.htmlText() != null;
        String card = under && !players && !links.isEmpty() ? links.getFirst() : null;
        return new Content(shape(m), words, blocks(m), links, ownMedia, card, players);
    }

    /** How {@code m} is drawn: deleted, a picture or sticker, a video playing in it, a voice note, a file, big emoji, or words. */
    static Shape shape(Message m) {
        if (m.deleted()) return Shape.DELETED;
        if (m.playsInline()) return Shape.INLINE_VIDEO;
        if (m.type() == MessageType.IMAGE || m.type() == MessageType.STICKER) return Shape.PICTURE;
        if (m.type() == MessageType.AUDIO && m.mediaUrl() != null) return Shape.AUDIO;
        if (m.isMedia()) return Shape.FILE;
        // A reply shows its quote above: big emoji alone, never under one.
        if (m.type() == MessageType.TEXT && MessageSpans.isJumboEmoji(m.body()) && m.replyToId() == null) return Shape.JUMBO;
        return Shape.WORDS;
    }

    /** Whether its words came as HTML, drawn as blocks: an emote is always its one line. */
    static boolean blocks(Message m) {
        return m.html() != null && m.type() != MessageType.EMOTE;
    }

    /** Its text as said: an emote as "* who does what". */
    private static String said(Message m) {
        return m.type() == MessageType.EMOTE ? "* " + m.senderName() + " " + m.body() : m.body();
    }
}
