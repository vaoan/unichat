package app.unichat.ui.emoji;

import app.unichat.model.MediaLibrary;
import app.unichat.model.Message;

/** A chat's message as a favourite or recent library item, by the core's rule. */
public final class MediaItems {
    private MediaItems() {}

    /** {@code m}'s sticker or GIF as the library keeps it ({@link MediaLibrary#of}, the core's rule). */
    public static MediaLibrary.Item of(Message m) {
        return MediaLibrary.of(m);
    }
}
