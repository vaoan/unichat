package app.unichat.service;

import app.unichat.api.MessageTree;
import app.unichat.api.Timeline.Content;
import app.unichat.api.Timeline.Shape;
import app.unichat.model.LinkPreview;
import app.unichat.model.Message;
import app.unichat.model.MessageType;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** What a message says and how it's drawn ({@link Content}), the same for every window. Pure, tested. */
public final class MessageContents {
    private MessageContents() {}

    /** {@code m}'s content. */
    public static Content of(Message m) {
        return new Content(shape(m), words(m), links(m));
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

    /** Its words as a tree: its HTML, or its text (an emote said as "* who does what"); none for a deleted one. */
    static List<MessageTree.Part> words(Message m) {
        if (m.deleted()) return List.of();
        String html = m.html();
        if (html != null && m.type() != MessageType.EMOTE) return MessageTrees.ofHtml(html);
        String body = m.type() == MessageType.EMOTE ? "* " + m.senderName() + " " + m.body() : m.body();
        return MessageTrees.ofText(body);
    }

    /** The web addresses it leads to: in its HTML or text, then its bridge's previews'. */
    static List<String> links(Message m) {
        Set<String> out = new LinkedHashSet<>(m.html() != null ? MessageTrees.links(m.html()) : MessageSpans.addresses(m.body()));
        m.linkPreviews().stream().map(LinkPreview::url).filter(u -> !u.isEmpty()).forEach(out::add);
        return List.copyOf(out);
    }
}
