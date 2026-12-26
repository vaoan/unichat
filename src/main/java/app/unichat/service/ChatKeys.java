package app.unichat.service;

import org.jspecify.annotations.Nullable;

/** The identity a chat keeps across installations: the same chat on a new server has a different room id. */
public final class ChatKeys {
    private static final String MATRIX = "matrix:";

    private ChatKeys() {}

    /** "&lt;protocol&gt;:&lt;channel&gt;" when both are known, else "matrix:&lt;roomId&gt;". */
    public static String of(@Nullable String protocol, @Nullable String channelId, String roomId) {
        return bridged(protocol, channelId) ? protocol + ":" + channelId : MATRIX + roomId;
    }

    /** Whether {@code key} is {@link #of} these, read without making it again (asked of every room after every sync). */
    public static boolean is(String key, @Nullable String protocol, @Nullable String channelId, String roomId) {
        if (bridged(protocol, channelId)) {
            String p = java.util.Objects.requireNonNull(protocol);
            String c = java.util.Objects.requireNonNull(channelId);
            return key.length() == p.length() + 1 + c.length() && key.startsWith(p) && key.charAt(p.length()) == ':' && key.endsWith(c);
        }
        return key.length() == MATRIX.length() + roomId.length() && key.startsWith(MATRIX) && key.endsWith(roomId);
    }

    /**
     * The key of a chat's kept texts: "&lt;protocol&gt;:&lt;channel&gt;", plus "/&lt;receiver&gt;" when the bridge says
     * which of the network's logins the portal belongs to (one network's two accounts would otherwise share a DM's key);
     * a chat with no bridge keeps its room id, so its key and files never change.
     */
    public static String texts(@Nullable String protocol, @Nullable String channelId, @Nullable String receiver, String roomId) {
        if (!bridged(protocol, channelId)) return roomId;
        return protocol + ":" + channelId + (receiver == null || receiver.isBlank() ? "" : "/" + receiver);
    }

    private static boolean bridged(@Nullable String protocol, @Nullable String channelId) {
        return protocol != null && !protocol.isBlank() && channelId != null && !channelId.isBlank();
    }
}
