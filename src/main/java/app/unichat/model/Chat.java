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

    /**
     * Counts the changes of what the chat shows: a setter that leaves its field as it was counts none. A sync tells the
     * windows only when it moved ({@code SyncProcessor}), and what's worked out from every chat (a server's tree) is kept
     * while no chat's count moved. The core's own count, never sent: a copy over the wire (transient) counts its own.
     */
    private final transient java.util.concurrent.atomic.AtomicLong version = new java.util.concurrent.atomic.AtomicLong();

    public Chat(String id) { this.id = id; }

    /** How many times what this chat shows has changed. */
    public long version() { return version.get(); }

    /**
     * Whether a field would change. A setter writes the field first, then counts it ({@link #counted}): whoever reads a
     * count sees the fields as they were when it was counted (the count is volatile), so what's kept by it is never older.
     */
    private static boolean differs(@Nullable Object was, @Nullable Object now) { return !java.util.Objects.equals(was, now); }

    private static boolean differs(boolean was, boolean now) { return was != now; }

    private static boolean differs(int was, int now) { return was != now; }

    /** A field just changed: counted after its write. */
    private void counted() { version.incrementAndGet(); } // the sync and a window's choice may both write

    public String id() { return id; }
    public Network network() { return network; }
    public void setNetwork(@Nullable Network network) {
        var v = network == null ? Network.MATRIX : network;
        if (differs(this.network, v)) {
            this.network = v;
            counted();
        }
    }
    public @Nullable String accountId() { return accountId; }
    public void setAccountId(@Nullable String accountId) {
        if (differs(this.accountId, accountId)) {
            this.accountId = accountId;
            counted();
        }
    }
    public boolean invite() { return invite; }
    public void setInvite(boolean invite) {
        if (differs(this.invite, invite)) {
            this.invite = invite;
            counted();
        }
    }
    public @Nullable String prefKey() { return prefKey; }
    public void setPrefKey(@Nullable String prefKey) { this.prefKey = prefKey; } // lesson-ok: chat-setter-counts, an identity, not shown
    public @Nullable String textKey() { return textKey; }
    public void setTextKey(@Nullable String textKey) { this.textKey = textKey; } // lesson-ok: chat-setter-counts, an identity, not shown
    public String title() { return title; }
    public void setTitle(@Nullable String title) {
        var v = title == null ? "" : title;
        if (differs(this.title, v)) {
            this.title = v;
            counted();
        }
    }
    public @Nullable String avatarUrl() { return avatarUrl; }
    public void setAvatarUrl(@Nullable String avatarUrl) {
        if (differs(this.avatarUrl, avatarUrl)) {
            this.avatarUrl = avatarUrl;
            counted();
        }
    }
    public boolean group() { return group; }
    public void setGroup(boolean group) {
        if (differs(this.group, group)) {
            this.group = group;
            counted();
        }
    }
    public int unreadCount() { return unreadCount; }
    public void setUnreadCount(int unreadCount) {
        var v = Math.max(0, unreadCount);
        if (differs(this.unreadCount, v)) {
            this.unreadCount = v;
            counted();
        }
    }
    public int mentionCount() { return mentionCount; }
    public void setMentionCount(int mentionCount) {
        var v = Math.max(0, mentionCount);
        if (differs(this.mentionCount, v)) {
            this.mentionCount = v;
            counted();
        }
    }
    public boolean markedUnread() { return markedUnread; }
    public void setMarkedUnread(boolean markedUnread) {
        if (differs(this.markedUnread, markedUnread)) {
            this.markedUnread = markedUnread;
            counted();
        }
    }
    public boolean favorite() { return favorite; }
    public void setFavorite(boolean favorite) {
        if (differs(this.favorite, favorite)) {
            this.favorite = favorite;
            counted();
        }
    }
    public boolean lowPriority() { return lowPriority; }
    public void setLowPriority(boolean lowPriority) {
        if (differs(this.lowPriority, lowPriority)) {
            this.lowPriority = lowPriority;
            counted();
        }
    }
    public boolean archived() { return archived; }
    public void setArchived(boolean archived) {
        if (differs(this.archived, archived)) {
            this.archived = archived;
            counted();
        }
    }
    public boolean muted() { return muted; }
    public void setMuted(boolean muted) {
        if (differs(this.muted, muted)) {
            this.muted = muted;
            counted();
        }
    }
    public boolean pinned() { return pinned; }
    public void setPinned(boolean pinned) {
        if (differs(this.pinned, pinned)) {
            this.pinned = pinned;
            counted();
        }
    }
    public @Nullable Instant reminderAt() { return reminderAt; }
    public void setReminderAt(@Nullable Instant reminderAt) {
        if (differs(this.reminderAt, reminderAt)) {
            this.reminderAt = reminderAt;
            counted();
        }
    }
    public Instant lastActivity() { return lastActivity; }
    public void setLastActivity(@Nullable Instant lastActivity) {
        var v = lastActivity == null ? Instant.EPOCH : lastActivity;
        if (differs(this.lastActivity, v)) {
            this.lastActivity = v;
            counted();
        }
    }
    public String lastPreview() { return lastPreview; }
    public void setLastPreview(@Nullable String lastPreview) {
        var v = lastPreview == null ? "" : lastPreview;
        if (differs(this.lastPreview, v)) {
            this.lastPreview = v;
            counted();
        }
    }
    public @Nullable String lastSenderName() { return lastSenderName; }
    public void setLastSenderName(@Nullable String lastSenderName) {
        if (differs(this.lastSenderName, lastSenderName)) {
            this.lastSenderName = lastSenderName;
            counted();
        }
    }
    public boolean lastOutgoing() { return lastOutgoing; }
    public @Nullable String topic() { return topic; }
    public void setTopic(@Nullable String topic) {
        if (differs(this.topic, topic)) {
            this.topic = topic;
            counted();
        }
    }
    public boolean bridgeBot() { return bridgeBot; }
    public void setBridgeBot(boolean bridgeBot) {
        if (differs(this.bridgeBot, bridgeBot)) {
            this.bridgeBot = bridgeBot;
            counted();
        }
    }
    public List<Member> members() { return members; } // lgtm[java/internal-representation-exposure] List.copyOf's, unmodifiable, a window's copy too (ModelCollectionsOverTheWireTest): ChatLiveFieldsTest's change is it throwing
    public void setMembers(List<Member> members) {
        var v = List.copyOf(members);
        if (differs(this.members, v)) {
            this.members = v;
            counted();
        }
    }
    /** Display names of members currently typing. */
    public Set<String> typing() { return typing; } // lgtm[java/internal-representation-exposure] unmodifiable, a window's copy too (ModelCollectionsOverTheWireTest): ChatLiveFieldsTest's change is it throwing
    /** In the order given: that's how they're named on screen. */
    public void setTyping(Set<String> names) {
        Set<String> now = Collections.unmodifiableSet(new LinkedHashSet<>(names));
        if (List.copyOf(typing).equals(List.copyOf(now))) return; // their order is shown too
        this.typing = now;
        counted();
    }

    public boolean isUnread() { return unreadCount > 0 || markedUnread; }

    /** Updates the inbox preview fields from the newest message. */
    public void applyLastMessage(Message m) {
        setLastActivity(m.timestamp());
        setLastPreview(m.preview());
        setLastSenderName(m.senderName());
        if (differs(lastOutgoing, m.outgoing())) {
            lastOutgoing = m.outgoing();
            counted();
        }
    }

    public RoomFeatures features() { return features; }
    public void setFeatures(@Nullable RoomFeatures f) {
        var v = f == null ? RoomFeatures.UNKNOWN : f;
        if (differs(this.features, v)) {
            this.features = v;
            counted();
        }
    }

    public boolean space() { return space; }
    public void setSpace(boolean space) {
        if (differs(this.space, space)) {
            this.space = space;
            counted();
        }
    }
    public boolean personalSpace() { return personalSpace; }
    public void setPersonalSpace(boolean personalSpace) {
        if (differs(this.personalSpace, personalSpace)) {
            this.personalSpace = personalSpace;
            counted();
        }
    }
    public List<String> spaceChildren() { return spaceChildren; }
    public void setSpaceChildren(List<String> children) {
        var v = List.copyOf(children);
        if (differs(this.spaceChildren, v)) {
            this.spaceChildren = v;
            counted();
        }
    }
    public Set<String> spaceParents() { return spaceParents; }
    public void setSpaceParents(Set<String> parents) {
        var v = Set.copyOf(parents);
        if (differs(this.spaceParents, v)) {
            this.spaceParents = v;
            counted();
        }
    }
}
