package app.unichat.ui.emoji;

import app.unichat.model.MediaLibrary;
import app.unichat.model.Message;
import app.unichat.model.MessageType;

import java.time.Instant;

/** Converts between chat messages and favourite/recent library items. */
public final class MediaItems {
    private MediaItems() {}

    /**
     * One's own sticker sent as a converted copy is the sticker it was made from; what others write there isn't trusted.
     * Only for a message with an address: what's offered for the library ({@code MessageActions}' FAVORITE, "Ver en
     * grande", what the chat shows) has one.
     */
    public static MediaLibrary.Item of(Message m) {
        MediaLibrary.Kind kind = m.type() == MessageType.STICKER ? MediaLibrary.Kind.STICKER : MediaLibrary.Kind.GIF;
        String url = java.util.Objects.requireNonNull(m.mediaUrl(), "a library item is offered only for a message with an address");
        MediaLibrary.Item item = new MediaLibrary.Item(kind, url, m.mimeType(), m.width(), m.height(), m.mediaInfo());
        return m.outgoing() ? MediaLibrary.original(item) : item;
    }


    /** A stand-in message so a library item loads like any chat media (thumbnail, then the animation). */
    static Message message(MediaLibrary.Item i) {
        Message m = new Message("lib-" + i.url(), "", "", "", false, Instant.EPOCH);
        m.setType(i.kind() == MediaLibrary.Kind.STICKER ? MessageType.STICKER : MessageType.IMAGE);
        m.setMediaUrl(i.url());
        m.setMimeType(i.mime());
        m.setSize(i.width(), i.height());
        return m;
    }
}
