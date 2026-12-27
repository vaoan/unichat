package app.unichat.service;

import app.unichat.model.Message;
import app.unichat.model.MessageType;

import java.util.List;

/**
 * What a message opens in a viewer, for every window: a photo, a video, a reel. A chat's pictures in order, for the
 * photo viewer to step through with ← and →: photos, and pictures sent as documents (the original, uncompressed), as
 * Telegram's viewer does. Stickers and reels stay on their own. Pure, tested.
 */
public final class Viewing {
    private Viewing() {}

    /** Whether {@code m} is one of the pictures the photo viewer steps through. */
    public static boolean isPicture(Message m) {
        if (m.mediaUrl() == null || m.deleted()) return false;
        if (m.type() == MessageType.IMAGE) return !m.isReelLink();
        return m.type() == MessageType.FILE && FilePreview.isPicture(m);
    }

    /** Whether {@code m} has something to open in a viewer: a photo, a video or a reel. */
    public static boolean viewable(Message m) {
        if (m.deleted()) return false;
        if (m.isReelLink()) return m.externalUrl() != null;
        return m.mediaUrl() != null && (m.type() == MessageType.VIDEO || isPicture(m));
    }

    /** The pictures of {@code timeline}, oldest first. */
    public static List<Message> pictures(List<Message> timeline) {
        return timeline.stream().filter(Viewing::isPicture).toList();
    }

    /** Where {@code m} is among {@code pictures}, by id; -1 if it isn't. */
    public static int indexOf(List<Message> pictures, Message m) {
        for (int i = 0; i < pictures.size(); i++) if (pictures.get(i).id().equals(m.id())) return i;
        return -1;
    }
}
