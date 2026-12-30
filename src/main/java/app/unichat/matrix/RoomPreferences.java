package app.unichat.matrix;

import app.unichat.bridge.BridgeTags;
import app.unichat.model.Chat;
import app.unichat.service.ChatKeys;
import app.unichat.service.PreferencesFile;
import app.unichat.service.PreferencesFile.Effective;
import app.unichat.service.PreferencesFile.ServerValues;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Between what the server says about each room and {@link PreferencesFile}, which decides: every chat shows what the
 * file says. The mute rule is the one thing that goes back (unread counts only come from the server), so this also
 * tracks which rule the server has and the writes on their way. Guarded by the processor's lock.
 */
final class RoomPreferences {
    private PreferencesFile file = PreferencesFile.inMemory();
    /** Rooms with a silent push rule; means nothing until {@link #rulesHeard}. */
    private Set<String> mutedRooms = new HashSet<>();
    private boolean rulesHeard;
    /** Mute writes queued or running, by room. */
    private final Map<String, Integer> writing = new HashMap<>();
    private final Map<String, Retry> retries = new HashMap<>();

    void use(PreferencesFile preferences) { file = preferences; }

    void hearRules(Set<String> muted) {
        mutedRooms = muted;
        rulesHeard = true;
    }

    /** What the cached sync said counts for nothing: only a real full sync comes next. */
    void forgetHeard(Collection<MatrixRoom> rooms) {
        mutedRooms = new HashSet<>();
        rulesHeard = false;
        for (MatrixRoom room : rooms) {
            room.serverTags = null;
            room.serverReminder = null;
            room.reminderKnown = false;
        }
    }

    /**
     * Brings every chat in line with the file; true if a chat changed. {@code serverAnswered} is false for a replayed
     * cache: old news is only previewed and must not change the file; it counts once the catch-up has what came after it.
     */
    boolean settle(Collection<MatrixRoom> rooms, boolean serverAnswered) {
        boolean[] changed = {false};
        file.batch(() -> {
            for (MatrixRoom room : rooms) {
                String key = keyOf(room, rooms);
                Effective e = serverAnswered ? file.reconcile(key, heard(room)) : file.preview(key, heard(room));
                if (show(room.chat, e)) changed[0] = true;
            }
        });
        return changed[0];
    }

    /**
     * The room's key now; a chat whose bridge state just arrived takes its entry and folders along. A bridged space
     * kept under the channel's key before ({@link ChatKeys#space}) takes that entry along too, unless a channel among
     * {@code all} has that key (an old Discord server's "#general"): then what was chosen there stays the channel's.
     * Whatever the file still holds under the room's own key ("matrix:&lt;room&gt;", what a chat had while its bridge
     * wasn't known, in this run or one of an older Unichat that didn't know its bridge) moves to the shared key each
     * time it's found, so a restart never leaves it behind.
     */
    String keyOf(MatrixRoom room, Collection<MatrixRoom> all) {
        String old = room.chat.prefKey();
        String key = room.space ? ChatKeys.space(room.bridgeProtocol, room.bridgeChannelId, room.id)
                : ChatKeys.of(room.bridgeProtocol, room.bridgeChannelId, room.id);
        String roomsOwn = ChatKeys.of(null, null, room.id);
        String kept = key;
        if (old != null && old.equals(key)) kept = old; // the same: the chat keeps the one it has, nothing made again
        else {
            if (old == null && room.space) old = spaceKeptBefore(room, key, all);
            if (old != null && !old.equals(roomsOwn)) file.rekey(old, key);
            room.chat.setPrefKey(key);
        }
        // Last, so what was chosen under a newer key stays: the room's key only fills in what wasn't.
        if (!roomsOwn.equals(kept) && file.holds(roomsOwn)) file.rekey(roomsOwn, kept);
        return kept;
    }

    /** The key {@code space}'s entry was kept under before spaces had their own, if it's its alone and not moved yet. */
    private @Nullable String spaceKeptBefore(MatrixRoom space, String key, Collection<MatrixRoom> all) {
        String before = ChatKeys.of(space.bridgeProtocol, space.bridgeChannelId, space.id);
        if (before.equals(key) || !file.has(before) || file.has(key)) return null;
        for (MatrixRoom r : all) {
            if (r != space && !r.space && before.equals(ChatKeys.of(r.bridgeProtocol, r.bridgeChannelId, r.id))) return null;
        }
        return before;
    }

    /**
     * After a change from outside /sync. A preview, so the rest of the chat stays as shown if the server hasn't answered
     * yet; once it has, every value heard is in the file and this is just the file.
     */
    void show(MatrixRoom room, Collection<MatrixRoom> all) { show(room.chat, file.preview(keyOf(room, all), heard(room))); }

    private static boolean show(Chat c, Effective e) {
        boolean same = c.archived() == e.archived() && c.muted() == e.muted() && c.favorite() == e.favorite()
                && c.lowPriority() == e.lowPriority() && c.pinned() == e.pinned() && Objects.equals(c.reminderAt(), e.reminder());
        if (same) return false;
        c.setArchived(e.archived());
        c.setMuted(e.muted());
        c.setFavorite(e.favorite());
        c.setLowPriority(e.lowPriority());
        c.setPinned(e.pinned());
        c.setReminderAt(e.reminder());
        return true;
    }

    /**
     * The server's word on each flag. Its m.favourite ({@link BridgeTags#PINNED_ON_NETWORK}) is a pin on the network,
     * whoever set it (a bridge, or another Matrix app on a plain room): heard as the chat's pin to the top beside
     * Unichat's own u.pinned, and no server ever says the favourite, which only the person chooses in Unichat.
     */
    private ServerValues heard(MatrixRoom room) {
        return new ServerValues(tag(room, SyncProcessor.TAG_ARCHIVED), rulesHeard ? mutedRooms.contains(room.id) : null,
                null, tag(room, BridgeTags.LOW_PRIORITY), tag(room, SyncProcessor.TAG_PINNED, BridgeTags.PINNED_ON_NETWORK),
                room.serverReminder, room.reminderKnown);
    }

    /** Whether the room has any of {@code names}; null before its tags were heard. */
    private static @Nullable Boolean tag(MatrixRoom room, String... names) {
        Set<String> tags = room.serverTags;
        if (tags == null) return null;
        for (String name : names) if (tags.contains(name)) return true;
        return false;
    }

    // ---------------------------------------------------------------- the mute rule

    /**
     * Rooms whose rule differs from the file, to the value the file has. After reconciling, a value that merely follows
     * the server can only differ if this server never said it (copied from another installation): that needs applying
     * too, and what the phone does here is already in the file, so it's never pushed back. Left out: rooms being
     * written, and rooms whose last write failed until their retry time.
     */
    Map<String, Boolean> mutesToApply(Collection<MatrixRoom> rooms, Instant now) {
        Map<String, Boolean> out = new LinkedHashMap<>();
        if (!rulesHeard) return out;
        for (MatrixRoom room : rooms) {
            if (room.invite || writing.containsKey(room.id)) continue;
            Retry retry = retries.get(room.id);
            if (retry != null && !retry.due(now)) continue;
            boolean wanted = file.current(keyOf(room, rooms)).muted();
            if (wanted != mutedRooms.contains(room.id)) out.put(room.id, wanted);
        }
        return out;
    }

    void writeStarted(String roomId) { writing.merge(roomId, 1, Integer::sum); }

    /** A write that worked counts as heard, so the sync before its echo doesn't ask for it again. */
    void writeFinished(String roomId, boolean muted, boolean ok, Instant now) {
        writing.computeIfPresent(roomId, (k, n) -> n > 1 ? n - 1 : null);
        if (ok) {
            if (muted) mutedRooms.add(roomId);
            else mutedRooms.remove(roomId);
            retries.remove(roomId);
            return;
        }
        retries.put(roomId, Retry.after(retries.get(roomId), now));
    }
}
