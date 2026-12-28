package app.unichat.ui.emoji;

import app.unichat.model.MediaLibrary;
import app.unichat.model.Message;
import app.unichat.model.MessageType;

import java.time.Instant;

/** Converts between chat messages and favourite/recent library items. */
public final class MediaItems {
    private MediaItems() {}

    /** {@code m}'s sticker or GIF as the library keeps it ({@link MediaLibrary#of}, the core's rule). */
    public static MediaLibrary.Item of(Message m) {
        return MediaLibrary.of(m);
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
