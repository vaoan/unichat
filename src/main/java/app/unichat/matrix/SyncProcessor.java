package app.unichat.matrix;

import app.unichat.model.Chat;
import app.unichat.model.Member;
import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
import app.unichat.model.MessageType;
import app.unichat.service.PreferencesFile;
import app.unichat.support.I18n;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static app.unichat.matrix.SyncEvents.applyContent;
import static app.unichat.matrix.SyncEvents.cleanName;
import static app.unichat.matrix.SyncEvents.isBot;
import static app.unichat.matrix.SyncEvents.stripReplyFallback;
import static app.unichat.matrix.SyncEvents.text;

/**
 * Turns Matrix /sync and /messages JSON into live {@link Chat} and {@link Message} objects.
 * No network, and not thread-safe: callers synchronize on the processor instance. Preferences aren't set here: what
 * arrives about them is kept raw on the room and {@link RoomPreferences} decides at the end of each response.
 */
final class SyncProcessor {
    static final String LOCAL_PREFIX = "local:";
    static String encryptedText() { return I18n.t("sync.encryptedMessage"); }
    static final String REMINDER_TYPE = "app.unichat.reminder";
    static final String TAG_ARCHIVED = "u.archived";
    static final String TAG_PINNED = "u.pinned";

    /** What changed in one processing step; the service turns it into listener callbacks. */
    static final class Result {
        boolean chatsChanged;
        final Set<String> messagesChanged = new LinkedHashSet<>();
        /** Chats whose typing the server said in this round (its end isn't always said: {@code service.TypingTimeout}). */
        final Set<String> typingHeard = new LinkedHashSet<>();
        /** New incoming live messages (not outgoing, not system), candidates for notifications. */
        final List<Message> newMessages = new ArrayList<>();
        /** Per room, the time up to which I've read (my own receipts, e.g. read on the phone). */
        final Map<String, Instant> readByMe = new HashMap<>();
        /** Rooms we were newly invited to. */
        final List<String> invites = new ArrayList<>();
        /** Back-pagination only: false when the start of the room was reached. */
        boolean hasMore = true;
        /** What bridges said about messages (event id → status), for {@link SendStatuses}. */
        final Map<String, String> sendStatuses = new HashMap<>();
        /** Our events a bridge couldn't send yet (not connected, no network), with why: they go again. */
        final Map<String, SendFailure> sendAgain = new HashMap<>();
        /** The bridge's own error for each failed send, for the log only: Go's text, never shown. */
        final Map<String, String> sendErrors = new HashMap<>();
    }

    private final String me;
    private final RoomFields fields;
    private final SystemMessages systemMessages;
    private final Reactions reactions;
    private final Map<String, MatrixRoom> rooms = new LinkedHashMap<>();
    private final Map<String, String> directRoomUser = new HashMap<>();
    private ObjectNode directContent = MatrixClient.JSON.createObjectNode();
    private final RoomPreferences preferences = new RoomPreferences();
    /**
     * Counts the changes of the rooms that their chats don't show: a state event (members, a bridge's ids, spaces), a
     * summary, a profile, a room coming or going. With every chat's {@link Chat#version} it says whether anything was
     * worked on since ({@link #stamp}): what's worked out from every room is kept while it says the same.
     */
    private final java.util.concurrent.atomic.AtomicLong stateTurn = new java.util.concurrent.atomic.AtomicLong();

    /** Where the rooms stand: unchanged while no room's state and no chat changed. */
    record Stamp(long state, long chats) {}

    /** The rooms as they stand now (a pass over them, reading a number each). Caller holds this processor's lock. */
    Stamp stamp() {
        long chats = 0;
        for (MatrixRoom r : rooms.values()) chats += r.chat.version(); // each only grows: the sum moves when one does
        return new Stamp(stateTurn.get(), chats);
    }

    SyncProcessor(String myUserId) {
        this.me = myUserId;
        this.fields = new RoomFields(me, directRoomUser);
        this.systemMessages = new SystemMessages(fields);
        this.reactions = new Reactions(me, this::addPending, this::applyPending);
        this.sendStatus = new SendStatusSync(reactions);
    }

    void refresh(MatrixRoom room) { fields.refresh(room); }

    Collection<MatrixRoom> rooms() { return rooms.values(); }
    @Nullable MatrixRoom room(@Nullable String id) { return id == null ? null : rooms.get(id); }
    @Nullable MatrixRoom removeRoom(String id) {
        MatrixRoom gone = rooms.remove(id);
        if (gone != null) stateTurn.incrementAndGet();
        return gone;
    }
    ObjectNode directContentCopy() { return directContent.deepCopy(); }

    // ---------------------------------------------------------------- preferences

    void setPreferences(PreferencesFile file) { preferences.use(file); }

    /** The key to use for this room in the preferences file, always computed. */
    String prefKey(MatrixRoom room) { return preferences.keyOf(room, rooms.values()); }

    /** Shows what the file says now, after a change from outside /sync. */
    void showPreferences(MatrixRoom room) { preferences.show(room, rooms.values()); }

    /** Every chat as the file now says (it was just replaced); true if one changed. */
    boolean settlePreferences() { return preferences.settle(rooms.values(), true); }

    /** Room → the mute rule to write: where the file and the server differ. */
    Map<String, Boolean> mutesToApply() { return mutesToApply(Instant.now()); }

    Map<String, Boolean> mutesToApply(Instant now) { return preferences.mutesToApply(rooms.values(), now); }

    void muteWriteStarted(String roomId) { preferences.writeStarted(roomId); }

    void muteWriteFinished(String roomId, boolean muted, boolean ok, Instant now) {
        preferences.writeFinished(roomId, muted, ok, now);
    }

    /** The cached token was rejected: a full sync follows, and what the cache said no longer counts. */
    void forgetServerValues() { preferences.forgetHeard(rooms.values()); }

    // ---------------------------------------------------------------- /sync

    /** Wakes whoever waits on this object for what the next sync brings (a bot's reply: {@code BotChat}). */
    Result process(JsonNode sync, boolean live) { return process(SyncParts.of(sync), live); }

    /** The same for an answer in parts: a whole sync streamed from disk a room at a time ({@link SyncFile}). */
    Result process(SyncParts sync, boolean live) {
        Result r = process(sync, live, true);
        synchronized (this) {
            notifyAll();
        }
        return r;
    }

    /** The sync saved on disk: everything shows at once, but preferences only count when the server answers. */
    Result replay(JsonNode cached) { return replay(SyncParts.of(cached)); }

    Result replay(SyncParts cached) { return process(cached, false, false); }

    private Result process(SyncParts sync, boolean live, boolean serverAnswered) {
        Result r = new Result();
        for (JsonNode ev : sync.accountData()) applyGlobalAccountData(ev, r);
        sync.rooms("join", (id, room) -> processJoined(id, room, live, r));
        sync.rooms("invite", (id, room) -> processInvite(id, room, r));
        sync.rooms("leave", (id, room) -> {
            if (removeRoom(id) != null) r.chatsChanged = true;
        });
        // Last: m.bridge state (the key), tags and the global rules are all in by now.
        if (preferences.settle(rooms.values(), serverAnswered)) r.chatsChanged = true;
        return r;
    }

    private void processJoined(String roomId, JsonNode j, boolean live, Result r) {
        boolean isNew = !rooms.containsKey(roomId);
        MatrixRoom room = rooms.computeIfAbsent(roomId, MatrixRoom::new);
        if (isNew || room.invite) stateTurn.incrementAndGet();
        room.invite = false;
        long shown = room.chat.version();

        JsonNode summary = j.path("summary");
        if (!summary.isEmpty()) stateTurn.incrementAndGet();
        SyncEvents.applySummary(room, summary);

        for (JsonNode ev : j.path("state").path("events")) applyState(room, ev);

        applyTimeline(room, j.path("timeline"), isNew, live, r);

        for (JsonNode ev : j.path("ephemeral").path("events")) applyEphemeral(room, ev, r);
        for (JsonNode ev : j.path("account_data").path("events")) applyRoomAccountData(room, ev);

        SyncEvents.applyUnread(room, j.path("unread_notifications"));

        fields.refresh(room);
        // Only what a chat shows changing tells the windows: a busy server's every sync (someone typing again, a receipt
        // by someone else, the same counts) made every window ask for its whole list again.
        if (isNew || room.chat.version() != shown) r.chatsChanged = true;
    }

    /** A joined room's timeline in a sync: a gap (limited) starts it over, then its events. */
    private void applyTimeline(MatrixRoom room, JsonNode tl, boolean isNew, boolean live, Result r) {
        boolean limited = tl.path("limited").asBoolean(false);
        if (limited && !isNew) {
            resetTimeline(room);
            r.messagesChanged.add(room.id);
        }
        String prev = text(tl, "prev_batch");
        if (isNew || limited) room.atStart = false; // what was loaded is gone: its history can be read again
        if (isNew || limited || (room.prevBatch == null && !room.atStart)) room.prevBatch = prev;
        for (JsonNode ev : tl.path("events")) processEvent(room, ev, null, live, r);
    }

    private void processInvite(String roomId, JsonNode j, Result r) {
        MatrixRoom room = rooms.get(roomId);
        if (room != null && !room.invite) return;
        if (room == null) {
            room = new MatrixRoom(roomId);
            room.invite = true;
            room.invitedAt = Instant.now();
            rooms.put(roomId, room);
            stateTurn.incrementAndGet();
            r.invites.add(roomId);
        }
        for (JsonNode ev : j.path("invite_state").path("events")) applyState(room, ev);
        fields.refresh(room);
        r.chatsChanged = true;
    }

    /** Drops loaded history after a gap (limited sync), keeping unsent local echoes. */
    private void resetTimeline(MatrixRoom room) {
        List<Message> keep = room.timeline.stream().filter(m -> m.id().startsWith(LOCAL_PREFIX)).toList();
        room.timeline.clear();
        room.byId.clear();
        room.reactionEvents.clear();
        room.refusedReactions.clear();
        room.pending.clear();
        room.editTs.clear();
        for (Message m : keep) {
            room.timeline.add(m);
            room.byId.put(m.id(), m);
        }
    }

    // ---------------------------------------------------------------- /messages

    /** Prepends a /messages (dir=b) page to the room's timeline. */
    Result processHistory(String roomId, JsonNode resp) {
        Result r = new Result();
        MatrixRoom room = rooms.get(roomId);
        if (room == null) {
            r.hasMore = false;
            return r;
        }
        for (JsonNode ev : resp.path("state")) learnMember(room, ev);
        List<JsonNode> chunk = new ArrayList<>();
        resp.path("chunk").forEach(chunk::add);
        List<Message> older = new ArrayList<>();
        for (int i = chunk.size() - 1; i >= 0; i--) processEvent(room, chunk.get(i), older, false, r);
        room.timeline.addAll(0, older);
        String end = text(resp, "end");
        room.atStart = end == null || chunk.isEmpty();
        room.prevBatch = room.atStart ? null : end;
        r.hasMore = !room.atStart;
        r.messagesChanged.add(roomId);
        if (!older.isEmpty()) {
            fields.refresh(room);
            r.chatsChanged = true;
        }
        return r;
    }

    // ---------------------------------------------------------------- state

    private void applyState(MatrixRoom room, JsonNode ev) {
        String type = text(ev, "type");
        String key = text(ev, "state_key");
        if (type == null || key == null) return;
        stateTurn.incrementAndGet();
        JsonNode c = ev.path("content");
        switch (type) {
            case "m.room.name" -> room.name = text(c, "name");
            case "m.room.avatar" -> room.avatar = text(c, "url");
            case "m.room.topic" -> room.topic = text(c, "topic");
            case "m.room.canonical_alias" -> room.canonicalAlias = text(c, "alias");
            case "m.room.create" -> {
                room.space = "m.space".equals(text(c, "type"));
                room.createdByBridge = isBot(text(ev, "sender"));
            }
            case "m.space.child" -> {
                if (c.isEmpty() || !c.has("via")) room.spaceChildOrder.remove(key);
                else room.spaceChildOrder.putIfAbsent(key, c.path("order").asText(""));
            }
            case "m.space.parent" -> {
                if (c.isEmpty() || !c.has("via")) room.spaceParents.remove(key);
                else room.spaceParents.add(key);
            }
            case "m.room.member" -> {
                String membership = text(c, "membership");
                if (membership != null) room.membership.put(key, membership);
                putMember(room, key, c);
                if (key.equals(me) && "invite".equals(membership)) room.inviter = text(ev, "sender");
                if (key.equals(me) && (c.path("is_direct").asBoolean(false)
                        || SyncEvents.prevContent(ev).path("is_direct").asBoolean(false))) {
                    room.directInvite = true;
                }
            }
            case "com.beeper.room_features" -> room.roomFeatures = c;
            case "m.bridge", "uk.half-shot.bridge" -> {
                String proto = text(c.path("protocol"), "id");
                if (!SyncEvents.bridgeSpeaksFor(text(ev, "sender"), proto, me)) return; // any member may send one
                if (proto != null) room.bridgeProtocol = proto;
                String rt = text(c, "com.beeper.room_type");
                if (rt != null) room.bridgeRoomType = rt;
                String channel = text(c.path("channel"), "id");
                if (channel != null) room.bridgeChannelId = channel;
                String receiver = text(c.path("channel"), "fi.mau.receiver");
                if (receiver != null) room.bridgeReceiver = receiver;
                room.keyTexts();
            }
            default -> { }
        }
    }

    private void putMember(MatrixRoom room, String userId, JsonNode content) {
        String name = text(content, "displayname");
        String avatar = text(content, "avatar_url");
        Member old = room.members.get(userId);
        if (old != null && name == null && avatar == null && !"join".equals(text(content, "membership"))) return;
        room.members.put(userId, new Member(userId, cleanName(name), avatar));
    }

    /** Fills in a profile fetched separately (lazy-loaded members); returns the rooms whose chat changed. */
    List<String> applyProfile(String userId, @Nullable String name, @Nullable String avatar) {
        List<String> changed = new ArrayList<>();
        for (MatrixRoom room : rooms.values()) {
            if (!room.membership.containsKey(userId) && !room.heroes.contains(userId)) continue;
            Member old = room.members.get(userId);
            String oldName = old == null ? null : old.name();
            if (oldName != null && !oldName.isBlank()) continue;
            room.members.put(userId, new Member(userId, cleanName(name), avatar != null ? avatar : old == null ? null : old.avatarUrl()));
            stateTurn.incrementAndGet();
            fields.refresh(room);
            changed.add(room.id);
        }
        return changed;
    }

    /** Users shown in a chat title or avatar without a known display name (to fetch their profile). */
    Set<String> unnamedUsers() {
        Set<String> out = new LinkedHashSet<>();
        for (MatrixRoom room : rooms.values()) {
            if (room.invite) continue;
            for (String u : fields.otherUsers(room)) {
                Member m = room.members.get(u);
                String name = m == null ? null : m.name();
                if ((name == null || name.isBlank()) && !isBot(u)) out.add(u);
            }
        }
        return out;
    }

    /** Older member events only fill in unknown profiles; they never override current state. */
    private void learnMember(MatrixRoom room, JsonNode ev) {
        if (!"m.room.member".equals(text(ev, "type"))) return;
        String key = text(ev, "state_key");
        if (key == null || room.members.containsKey(key)) return;
        stateTurn.incrementAndGet();
        putMember(room, key, ev.path("content"));
        String membership = text(ev.path("content"), "membership");
        if (membership != null) room.membership.putIfAbsent(key, membership);
    }

    // ---------------------------------------------------------------- timeline

    /** {@code older} is null for live/sync events (appended), or the batch being prepended. */
    private void processEvent(MatrixRoom room, JsonNode ev, @Nullable List<Message> older, boolean live, Result r) {
        String type = text(ev, "type");
        String id = text(ev, "event_id");
        String sender = text(ev, "sender");
        if (type == null || id == null || sender == null) return;
        if (ev.has("state_key")) {
            if (older == null) applyState(room, ev);
            else learnMember(room, ev);
        }
        Message known = room.byId.get(id);
        if (known != null) {
            takeServerEvent(room, known, ev, r);
            return;
        }
        if (Reactions.known(room, id)) return;

        JsonNode content = ev.path("content");
        boolean redacted = ev.path("unsigned").has("redacted_because");
        switch (type) {
            case "m.room.message", "m.sticker" -> {
                JsonNode rel = content.path("m.relates_to");
                if ("m.replace".equals(text(rel, "rel_type"))) {
                    applyEdit(room, ev, r);
                    return;
                }
                // The bridge's "may not have been bridged: <Go's error>": the message's own note says it in the person's words.
                if (SendStatusSync.hidden(room, ev, me)) return;
                Message m = newMessage(room, ev, id, sender);
                if (redacted || content.isEmpty()) {
                    m.setDeleted(true);
                } else {
                    String replyTo = text(rel.path("m.in_reply_to"), "event_id");
                    String body = text(content, "body");
                    if (replyTo != null) {
                        m.setReplyToId(replyTo);
                        body = stripReplyFallback(body);
                    }
                    String msgtype = type.equals("m.sticker") ? "m.sticker" : text(content, "msgtype");
                    applyContent(m, msgtype, body, content);
                }
                addMessage(room, m, ev, older, live, r);
            }
            case "m.room.encrypted" -> {
                Message m = newMessage(room, ev, id, sender);
                m.setType(MessageType.SYSTEM);
                m.setBody(encryptedText());
                if (redacted) m.setDeleted(true);
                addMessage(room, m, ev, older, live, r);
            }
            case "m.reaction" -> {
                if (!redacted) reactions.apply(room, ev, r);
            }
            case "m.room.redaction" -> applyRedaction(room, ev, r);
            case SendStatusSync.SEND_STATUS -> sendStatus.apply(room, ev, r, this::addPending);
            default -> {
                if (!ev.has("state_key") || redacted) return;
                String text = systemMessages.of(room, ev);
                if (text == null) return;
                Message m = newMessage(room, ev, id, sender);
                m.setType(MessageType.SYSTEM);
                m.setBody(text);
                addMessage(room, m, ev, older, live, r);
            }
        }
    }

    /**
     * A message fetched on its own (a reply's original, older than what's loaded), read like one in the timeline but
     * not added to it. Null when the room is unknown or the event isn't a message.
     */
    @Nullable Message standalone(String roomId, JsonNode ev) {
        MatrixRoom room = rooms.get(roomId);
        String type = text(ev, "type");
        String id = text(ev, "event_id");
        if (room == null || id == null || type == null || !("m.room.message".equals(type) || "m.sticker".equals(type))) return null;
        // A server always says who sent it; without that it's still the message, by nobody known.
        String sender = text(ev, "sender");
        Message m = newMessage(room, ev, id, sender != null ? sender : "");
        JsonNode content = ev.path("content");
        if (ev.path("unsigned").has("redacted_because") || content.isEmpty()) {
            m.setDeleted(true);
            return m;
        }
        String body = text(content, "body");
        if (text(content.path("m.relates_to").path("m.in_reply_to"), "event_id") != null) body = stripReplyFallback(body);
        applyContent(m, type.equals("m.sticker") ? "m.sticker" : text(content, "msgtype"), body, content);
        return m;
    }

    private Message newMessage(MatrixRoom room, JsonNode ev, String id, String sender) {
        long ts = ev.path("origin_server_ts").asLong(0);
        return new Message(id, room.id, sender, fields.nameOf(room, sender), me.equals(sender),
                Instant.ofEpochMilli(ts));
    }

    private void addMessage(MatrixRoom room, Message m, JsonNode ev, @Nullable List<Message> older, boolean live, Result r) {
        r.messagesChanged.add(room.id);
        String txn = text(ev.path("unsigned"), "transaction_id");
        if (older == null && txn != null) {
            Message local = room.byId.remove(LOCAL_PREFIX + txn);
            if (local != null) {
                int idx = room.timeline.indexOf(local);
                if (idx >= 0) room.timeline.set(idx, m);
                else room.timeline.add(m);
                room.byId.put(m.id(), m);
                applyPending(room, m.id(), r);
                return;
            }
        }
        room.byId.put(m.id(), m);
        if (older != null) older.add(m);
        else room.addInOrder(m);
        applyPending(room, m.id(), r);
        if (live && older == null && !m.outgoing() && m.type() != MessageType.SYSTEM) r.newMessages.add(m);
    }

    private void applyPending(MatrixRoom room, String targetId, Result r) {
        List<JsonNode> list = room.pending.remove(targetId);
        if (list == null) return;
        for (JsonNode ev : list) {
            switch (String.valueOf(text(ev, "type"))) {
                case "m.reaction" -> reactions.apply(room, ev, r);
                case SendStatusSync.SEND_STATUS -> sendStatus.apply(room, ev, r, this::addPending);
                default -> applyEdit(room, ev, r);
            }
        }
    }

    /** Our sends as the bridges report them; the sender says which go again. */
    final SendStatusSync sendStatus;

    /** Events kept per room waiting for their target; the oldest go past this. */
    static final int MAX_PENDING = 500;

    /** Waits for {@code targetId} to load; a target that never does (deleted, too far back) can't fill the memory. */
    private void addPending(MatrixRoom room, String targetId, JsonNode ev) {
        List<JsonNode> list = room.pending.remove(targetId);
        if (list == null) list = new ArrayList<>();
        list.add(ev);
        room.pending.put(targetId, list); // last: waited for the shortest
        int over = room.pending.values().stream().mapToInt(List::size).sum() - MAX_PENDING;
        for (var it = room.pending.values().iterator(); over > 0 && it.hasNext(); ) {
            List<JsonNode> oldest = it.next();
            while (over > 0 && !oldest.isEmpty()) {
                oldest.removeFirst();
                over--;
            }
            if (oldest.isEmpty()) it.remove();
        }
    }

    private void applyEdit(MatrixRoom room, JsonNode ev, Result r) {
        if (ev.path("unsigned").has("redacted_because")) return;
        JsonNode content = ev.path("content");
        String target = text(content.path("m.relates_to"), "event_id");
        if (target == null) return;
        Message t = room.byId.get(target);
        if (t == null) {
            addPending(room, target, ev);
            return;
        }
        if (!t.senderId().equals(text(ev, "sender"))) return;
        long ts = ev.path("origin_server_ts").asLong(0);
        Long prev = room.editTs.get(target);
        if (prev != null && prev > ts) return;
        room.editTs.put(target, ts);
        JsonNode nc = content.has("m.new_content") ? content.get("m.new_content") : content;
        String body = text(nc, "body");
        if (body == null) return;
        if (t.isMedia() && text(nc, "url") == null) {
            t.setBody(body.equals(t.fileName()) ? "" : body);
            t.setHtml(t.caption() == null ? null : MessageHtml.of(nc)); // the new caption's formatting, not the old one's
        } else {
            String msgtype = text(nc, "msgtype");
            if (msgtype == null) msgtype = "m.text";
            applyContent(t, msgtype, body, nc);
        }
        t.setEdited(true);
        r.messagesChanged.add(room.id);
        r.chatsChanged = true;
    }

    private void applyRedaction(MatrixRoom room, JsonNode ev, Result r) {
        String target = text(ev.path("content"), "redacts");
        if (target == null) target = text(ev, "redacts");
        if (target != null) redact(room, target, r);
    }

    /** Applies a redaction of {@code targetId}: removes a reaction or marks a message deleted. */
    void redact(MatrixRoom room, String targetId, Result r) {
        if (Reactions.remove(room, targetId, r)) return;
        Message m = room.byId.get(targetId);
        if (m != null && m.outgoing() && (m.status() == MessageStatus.FAILED || m.status() == MessageStatus.SENDING)) {
            // One of ours that never got through, redacted because it went again: it leaves, no "deleted" in its place.
            room.byId.remove(targetId);
            room.timeline.remove(m);
            r.messagesChanged.add(room.id);
            r.chatsChanged = true;
            fields.refresh(room);
            return;
        }
        if (m != null && !m.deleted()) {
            m.markDeleted();
            r.messagesChanged.add(room.id);
            r.chatsChanged = true;
            fields.refresh(room);
        }
    }

    // ---------------------------------------------------------------- ephemeral & account data

    private void applyEphemeral(MatrixRoom room, JsonNode ev, Result r) {
        String type = text(ev, "type");
        JsonNode c = ev.path("content");
        if ("m.typing".equals(type)) {
            Set<String> typing = new LinkedHashSet<>();
            for (JsonNode u : c.path("user_ids")) {
                String uid = u.asText();
                if (!uid.equals(me)) typing.add(fields.nameOf(room, uid));
            }
            room.chat.setTyping(typing); // a change shown: told with the room's other changes (processJoined)
            r.typingHeard.add(room.chat.id());
        } else if ("m.receipt".equals(type)) {
            for (Map.Entry<String, JsonNode> e : c.properties()) {
                boolean byOther = false;
                for (Iterator<String> users = e.getValue().path("m.read").fieldNames(); users.hasNext(); ) {
                    if (!users.next().equals(me)) byOther = true;
                }
                for (String kind : new String[]{"m.read", "m.read.private"}) {
                    JsonNode mine = e.getValue().path(kind).path(me);
                    if (mine.isMissingNode()) continue;
                    // Read up to that message (its time); a message not loaded here: when the receipt was sent.
                    Message read = room.byId.get(e.getKey());
                    Instant t = read != null ? read.timestamp() : Instant.ofEpochMilli(mine.path("ts").asLong(0));
                    r.readByMe.merge(room.id, t, (a, b) -> a.isAfter(b) ? a : b);
                }
                if (byOther && markReadUpTo(room, e.getKey())) r.messagesChanged.add(room.id);
            }
        }
    }

    /** Marks outgoing messages up to {@code eventId} as READ; returns true if anything changed. */
    private boolean markReadUpTo(MatrixRoom room, String eventId) {
        Message target = room.byId.get(eventId);
        int idx = target == null ? -1 : room.timeline.indexOf(target);
        boolean changed = false;
        for (int i = 0; i <= idx; i++) {
            Message m = room.timeline.get(i);
            if (m.outgoing() && (m.status() == MessageStatus.SENT || m.status() == MessageStatus.DELIVERED)) {
                m.setStatus(MessageStatus.READ);
                changed = true;
            }
        }
        return changed;
    }

    private void applyRoomAccountData(MatrixRoom room, JsonNode ev) {
        String type = text(ev, "type");
        JsonNode c = ev.path("content");
        if (type == null) return;
        Chat chat = room.chat;
        switch (type) {
            case "m.tag" -> {
                room.serverTags = new HashSet<>();
                c.path("tags").fieldNames().forEachRemaining(room.serverTags::add);
            }
            case "m.marked_unread" -> {
                room.markedUnreadStable = true;
                chat.setMarkedUnread(c.path("unread").asBoolean(false));
            }
            case "com.famedly.marked_unread" -> {
                if (!room.markedUnreadStable) chat.setMarkedUnread(c.path("unread").asBoolean(false));
            }
            case REMINDER_TYPE -> {
                long ts = c.path("ts").asLong(0);
                room.serverReminder = ts > 0 ? Instant.ofEpochMilli(ts) : null;
                room.reminderKnown = true;
            }
            default -> { }
        }
    }

    private void applyGlobalAccountData(JsonNode ev, Result r) {
        String type = text(ev, "type");
        JsonNode c = ev.path("content");
        if ("m.direct".equals(type) && c.isObject()) {
            directContent = (ObjectNode) c.deepCopy();
            directRoomUser.clear();
            for (Map.Entry<String, JsonNode> e : c.properties()) {
                for (JsonNode roomId : e.getValue()) directRoomUser.put(roomId.asText(), e.getKey());
            }
            rooms.values().forEach(this::refresh);
            r.chatsChanged = true;
        } else if ("m.push_rules".equals(type)) {
            preferences.hearRules(SyncEvents.mutedRoomsFrom(c));
            r.chatsChanged = true;
        }
    }

    // ---------------------------------------------------------------- local echo & helpers for the service

    /** Appends an outgoing message shown while it is being sent. */
    Message addLocalEcho(String roomId, String txnId, Consumer<Message> init) {
        MatrixRoom room = rooms.get(roomId);
        Message m = new Message(LOCAL_PREFIX + txnId, roomId, me, room == null ? null : fields.nameOf(room, me), true, Instant.now());
        m.setStatus(MessageStatus.SENDING);
        init.accept(m);
        if (room != null) {
            room.timeline.add(m);
            room.byId.put(m.id(), m);
            room.chat.applyLastMessage(m);
        }
        return m;
    }

    /** The server accepted a local echo: swap it for a message with the real event id (unless sync already did). */
    void confirmLocalEcho(String roomId, String txnId, @Nullable String eventId) {
        MatrixRoom room = rooms.get(roomId);
        if (room == null) return;
        Message local = room.byId.remove(LOCAL_PREFIX + txnId);
        if (local == null) return;
        int idx = room.timeline.indexOf(local);
        if (eventId == null || room.byId.containsKey(eventId)) {
            if (idx >= 0) room.timeline.remove(idx);
            return;
        }
        Message real = local.withId(eventId);
        real.setStatus(MessageStatus.SENT);
        if (idx >= 0) room.timeline.set(idx, real);
        else room.timeline.add(real);
        room.byId.put(eventId, real);
        Result ignored = new Result();
        applyPending(room, eventId, ignored);
        fields.refresh(room);
    }

    /**
     * A message confirmed from the send's answer (only an event id) still has its echo's time, from before the upload;
     * its event, when the sync brings it, has the server's. Kept, an answer saved meanwhile moved autosave's mark past
     * what I sent, and it was never saved. A file of mine takes the event's address too, in place of the disk's.
     */
    private void takeServerEvent(MatrixRoom room, Message known, JsonNode ev, Result r) {
        long ts = ev.path("origin_server_ts").asLong(0);
        Instant server = Instant.ofEpochMilli(ts);
        boolean time = known.outgoing() && ts > 0 && !known.timestamp().equals(server);
        boolean media = SyncEvents.takesServerMedia(known, ev.path("content"));
        if (!time && !media) return;
        Message fixed = known.withTimestamp(time ? server : known.timestamp());
        if (media) SyncEvents.applyMedia(fixed, ev.path("content"));
        int idx = room.timeline.indexOf(known);
        if (idx >= 0) room.timeline.set(idx, fixed);
        room.byId.put(fixed.id(), fixed);
        fields.refresh(room);
        r.messagesChanged.add(room.id);
    }

    void failLocalEcho(String roomId, String txnId) {
        MatrixRoom room = rooms.get(roomId);
        Message local = room == null ? null : room.byId.get(LOCAL_PREFIX + txnId);
        if (local != null) local.setStatus(MessageStatus.FAILED);
    }

    void removeLocal(String roomId, String messageId) {
        MatrixRoom room = rooms.get(roomId);
        if (room == null) return;
        Message m = room.byId.remove(messageId);
        if (m != null) {
            room.timeline.remove(m);
            fields.refresh(room);
        }
    }

    /** Records a reaction we just sent so the sync echo is deduplicated and it can be removed later. */
    void registerOwnReaction(String roomId, @Nullable String eventId, String targetId, String key) {
        MatrixRoom room = rooms.get(roomId);
        if (room == null || eventId == null) return;
        reactions.register(room, eventId, targetId, key);
    }

    /** Event id of my reaction {@code key} on {@code targetId}, or null. */
    @Nullable String ownReactionEvent(String roomId, String targetId, String key) {
        MatrixRoom room = rooms.get(roomId);
        return room == null ? null : reactions.own(room, targetId, key);
    }

    /** {@link Reactions#forgetRefused}. */
    @Nullable String forgetRefusedReaction(String roomId, String targetId, String key) {
        MatrixRoom room = rooms.get(roomId);
        return room == null ? null : reactions.forgetRefused(room, targetId, key);
    }

    /** Why my reaction {@code eventId} didn't reach the network, or null when it did or isn't there any more. */
    @Nullable SendFailure refusedReaction(String roomId, String eventId) {
        MatrixRoom room = rooms.get(roomId);
        MatrixRoom.Refused refused = room == null ? null : room.refusedReactions.get(eventId);
        return refused == null ? null : refused.why();
    }

    /** Newest server-side event id in the loaded timeline. */
    @Nullable String lastEventId(String roomId) {
        MatrixRoom room = rooms.get(roomId);
        if (room == null) return null;
        for (int i = room.timeline.size() - 1; i >= 0; i--) {
            String id = room.timeline.get(i).id();
            if (!id.startsWith(LOCAL_PREFIX)) return id;
        }
        return null;
    }

    /** The newest message someone else sent in the room that the server has; null if there's none loaded. */
    @Nullable String lastIncomingEventId(String roomId) {
        MatrixRoom room = rooms.get(roomId);
        if (room == null) return null;
        for (int i = room.timeline.size() - 1; i >= 0; i--) {
            Message m = room.timeline.get(i);
            if (!m.outgoing() && !m.id().startsWith(LOCAL_PREFIX)) return m.id();
        }
        return null;
    }

}
