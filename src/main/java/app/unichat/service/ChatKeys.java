package app.unichat.service;

import org.jspecify.annotations.Nullable;

/** The identity a chat keeps across installations: the same chat on a new server has a different room id. */
public final class ChatKeys {
    private ChatKeys() {}

    /** "&lt;protocol&gt;:&lt;channel&gt;" when both are known, else "matrix:&lt;roomId&gt;". */
    public static String of(@Nullable String protocol, @Nullable String channelId, String roomId) {
        return bridged(protocol, channelId) ? protocol + ":" + channelId : "matrix:" + roomId;
    }

    /**
     * A bridged space's key, "&lt;protocol&gt;:space:&lt;channel&gt;": a Discord server's space has the server's id as its channel,
     * and a server made before 2017 has a channel (its first, "#general") with that same id, so the two never share one
     * (archiving that channel archived, and in time removed, the whole server).
     */
    public static String space(@Nullable String protocol, @Nullable String channelId, String roomId) {
        return bridged(protocol, channelId) ? protocol + ":space:" + channelId : "matrix:" + roomId;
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
