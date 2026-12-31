package app.unichat.model;

import org.jspecify.annotations.Nullable;

/**
 * What a chat that saves what it receives can save, each chosen on its own (the chat's options). {@link #TEXTS}: a copy
 * of what's said, to read what was deleted later.
 */
public enum SaveKind {
    PHOTOS, VIDEOS, AUDIO, DOCUMENTS, GIFS, LINKS, TEXTS;

    /**
     * What a chat offers to save: never the texts of a bridge's bot chat, where sign-ins send their secrets (a token,
     * cookies, a password) as my messages.
     */
    public static java.util.List<SaveKind> offered(Chat chat) {
        return java.util.Arrays.stream(values()).filter(k -> k != TEXTS || !chat.bridgeBot()).toList();
    }

    /** Of {@code kinds}, what {@code chat} saves ({@link #offered}). */
    public static java.util.Set<SaveKind> savedIn(Chat chat, java.util.Set<SaveKind> kinds) {
        if (!chat.bridgeBot() || !kinds.contains(TEXTS)) return kinds;
        java.util.Set<SaveKind> out = java.util.EnumSet.copyOf(kinds);
        out.remove(TEXTS);
        return out;
    }

    /** Whether {@code kinds} has any saved as a file: anything but the texts, which are kept apart. */
    public static boolean anyFile(java.util.Set<SaveKind> kinds) {
        return kinds.stream().anyMatch(k -> k != TEXTS);
    }

    /** The kind of {@code m}'s media; null for a sticker or a message without media (links and texts are apart). */
    public static @Nullable SaveKind of(Message m) {
        if (m.mediaUrl() == null || !m.isMedia()) return null;
        if (m.isGif()) return GIFS;
        return switch (m.type()) {
            case IMAGE -> PHOTOS;
            case VIDEO -> VIDEOS;
            case AUDIO -> AUDIO;
            case FILE -> DOCUMENTS;
            default -> null;
        };
    }
}
