package app.unichat.model;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A conversation from any network. Mutable: services update it in place and then fire
 * {@link app.unichat.service.ChatService.Listener#chatsChanged}.
 */
public final class Chat {
    private final String id;
    private Network network = Network.MATRIX;
    /** {@link Account#id()} of the login this chat comes through; null when unknown. */
    private @Nullable String accountId;
    /** Identity of this chat in the preferences file ({@link app.unichat.service.ChatKeys}); null until computed. */
    private @Nullable String prefKey;
    /**
     * Identity of this chat's kept texts, the same on every server ({@link app.unichat.service.ChatKeys#texts}); null
     * until known, and then its room id stands in. Volatile: set by the sync, read by autosave's texts thread.
     */
    private volatile @Nullable String textKey;
    private String title = "";
    private @Nullable String avatarUrl;
    private boolean group;
    private int unreadCount;
    private int mentionCount;
    private boolean markedUnread;
    private boolean favorite;
    private boolean lowPriority;
    private boolean archived;
    private boolean muted;
    /** Invited, not joined yet. */
    private boolean invite;
    private boolean pinned;
    private @Nullable Instant reminderAt;
    private Instant lastActivity = Instant.EPOCH;
    private String lastPreview = "";
    private @Nullable String lastSenderName;
    private boolean lastOutgoing;
    private @Nullable String topic;
    /** True for the DM with a bridge bot (account management), hidden from the inbox. */
    private boolean bridgeBot;
    /** What this chat's network supports (from its bridge); UNKNOWN offers everything. */
    private RoomFeatures features = RoomFeatures.UNKNOWN;
    /** A Matrix space: a container (bridge folder, Discord server, Telegram forum), never a chat itself. */
    private boolean space;
    /** The bridge's per-network folder of every chat (not a group of its own). */
    private boolean personalSpace;
    private List<String> spaceChildren = List.of();
    private Set<String> spaceParents = Set.of();
    /** Never changed: replaced whole, so the UI can read them while the sync thread writes. */
    private volatile List<Member> members = List.of();
    private volatile Set<String> typing = Set.of();

    public Chat(String id) { this.id = id; }

    public String id() { return id; }
    public Network network() { return network; }
    public void setNetwork(@Nullable Network network) { this.network = network == null ? Network.MATRIX : network; }
    public @Nullable String accountId() { return accountId; }
    public void setAccountId(@Nullable String accountId) { this.accountId = accountId; }
    public boolean invite() { return invite; }
    public void setInvite(boolean invite) { this.invite = invite; }
    public @Nullable String prefKey() { return prefKey; }
    public void setPrefKey(@Nullable String prefKey) { this.prefKey = prefKey; }
    public @Nullable String textKey() { return textKey; }
    public void setTextKey(@Nullable String textKey) { this.textKey = textKey; }
    public String title() { return title; }
    public void setTitle(@Nullable String title) { this.title = title == null ? "" : title; }
    public @Nullable String avatarUrl() { return avatarUrl; }
    public void setAvatarUrl(@Nullable String avatarUrl) { this.avatarUrl = avatarUrl; }
    public boolean group() { return group; }
    public void setGroup(boolean group) { this.group = group; }
    public int unreadCount() { return unreadCount; }
    public void setUnreadCount(int unreadCount) { this.unreadCount = Math.max(0, unreadCount); }
    public int mentionCount() { return mentionCount; }
    public void setMentionCount(int mentionCount) { this.mentionCount = Math.max(0, mentionCount); }
    public boolean markedUnread() { return markedUnread; }
    public void setMarkedUnread(boolean markedUnread) { this.markedUnread = markedUnread; }
    public boolean favorite() { return favorite; }
    public void setFavorite(boolean favorite) { this.favorite = favorite; }
    public boolean lowPriority() { return lowPriority; }
    public void setLowPriority(boolean lowPriority) { this.lowPriority = lowPriority; }
    public boolean archived() { return archived; }
    public void setArchived(boolean archived) { this.archived = archived; }
    public boolean muted() { return muted; }
    public void setMuted(boolean muted) { this.muted = muted; }
    public boolean pinned() { return pinned; }
    public void setPinned(boolean pinned) { this.pinned = pinned; }
    public @Nullable Instant reminderAt() { return reminderAt; }
    public void setReminderAt(@Nullable Instant reminderAt) { this.reminderAt = reminderAt; }
    public Instant lastActivity() { return lastActivity; }
    public void setLastActivity(@Nullable Instant lastActivity) { this.lastActivity = lastActivity == null ? Instant.EPOCH : lastActivity; }
    public String lastPreview() { return lastPreview; }
    public void setLastPreview(@Nullable String lastPreview) { this.lastPreview = lastPreview == null ? "" : lastPreview; }
    public @Nullable String lastSenderName() { return lastSenderName; }
    public void setLastSenderName(@Nullable String lastSenderName) { this.lastSenderName = lastSenderName; }
    public boolean lastOutgoing() { return lastOutgoing; }
    public @Nullable String topic() { return topic; }
    public void setTopic(@Nullable String topic) { this.topic = topic; }
    public boolean bridgeBot() { return bridgeBot; }
    public void setBridgeBot(boolean bridgeBot) { this.bridgeBot = bridgeBot; }
    public List<Member> members() { return members; } // lgtm[java/internal-representation-exposure] List.copyOf's, unmodifiable: ChatLiveFieldsTest's change is it throwing
    public void setMembers(List<Member> members) { this.members = List.copyOf(members); }
    /** Display names of members currently typing. */
    public Set<String> typing() { return typing; } // lgtm[java/internal-representation-exposure] unmodifiable: ChatLiveFieldsTest's change is it throwing
    /** In the order given: that's how they're named on screen. */
    public void setTyping(Set<String> names) { this.typing = Collections.unmodifiableSet(new LinkedHashSet<>(names)); }

    public boolean isUnread() { return unreadCount > 0 || markedUnread; }

    /** Updates the inbox preview fields from the newest message. */
    public void applyLastMessage(Message m) {
        lastActivity = m.timestamp();
        lastPreview = m.preview();
        lastSenderName = m.senderName();
        lastOutgoing = m.outgoing();
    }

    public RoomFeatures features() { return features; }
    public void setFeatures(@Nullable RoomFeatures f) { this.features = f == null ? RoomFeatures.UNKNOWN : f; }

    public boolean space() { return space; }
    public void setSpace(boolean space) { this.space = space; }
    public boolean personalSpace() { return personalSpace; }
    public void setPersonalSpace(boolean personalSpace) { this.personalSpace = personalSpace; }
    public List<String> spaceChildren() { return spaceChildren; }
    public void setSpaceChildren(List<String> children) { this.spaceChildren = List.copyOf(children); }
    public Set<String> spaceParents() { return spaceParents; }
    public void setSpaceParents(Set<String> parents) { this.spaceParents = Set.copyOf(parents); }
}
