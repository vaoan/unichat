package app.unichat.bridge;

/**
 * The room tags the bridges are configured to put on chats ({@code server/BridgeConfig}) and Unichat reads from them
 * ({@code matrix/RoomPreferences}): one name for both ends, so a bridge never tags with one Unichat doesn't read.
 */
public final class BridgeTags {
    /** Chats archived on the network (WhatsApp's {@code archive_tag}). */
    public static final String ARCHIVED = "u.archived";
    /**
     * Chats pinned on the network (WhatsApp's and X's {@code pinned_tag}; Telegram's pinned dialogs, hard-coded): read
     * as the chat's pin to the top, never as a favourite, which only the person chooses in Unichat. Not Unichat's own
     * {@code u.pinned}: an unpin tags "", and bridgev2's TagRoom then takes off only m.favourite and m.lowpriority
     * (mautrix-go bridgev2/matrix/intent.go), so a u.pinned would stay pinned for good.
     */
    public static final String PINNED_ON_NETWORK = "m.favourite";
    /** Low priority on the network (bridgev2's default list of tags it bridges). */
    public static final String LOW_PRIORITY = "m.lowpriority";

    private BridgeTags() {}
}
