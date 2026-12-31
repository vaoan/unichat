package app.unichat.matrix;

import app.unichat.api.Preferences;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.service.ChatReader;
import app.unichat.service.ChatService.Listener;
import app.unichat.service.PreferencesFile;
import app.unichat.service.PreferencesFile.Flag;
import app.unichat.service.SpaceRule;
import app.unichat.service.SyncedMessage;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import static app.unichat.matrix.MatrixClient.CLIENT;
import static app.unichat.support.Urls.enc;

/** What you change about a chat: read state, favourite, archive, mute, pin, reminder, join and leave. */
final class ChatActions {
    /**
     * Events of others' messages a receipt would read, as the server counts them: {@link SyncedMessage#newestIncoming}'s,
     * and one still encrypted (a system line here, but read by a receipt before it all the same).
     */
    private static final Set<String> MESSAGES = Set.of("m.room.message", "m.sticker", "m.room.encrypted");
    /** What an event of {@link #MESSAGES} relates as when it isn't a message of its own: an edit, a reaction. */
    private static final Set<String> NOT_MESSAGES = Set.of("m.replace", "m.annotation");
    /** How far back the server is asked for the newest message someone else sent. */
    private static final int NEWEST_ASKED = 20;

    private final MatrixCore core;
    private final MatrixClient client;
    private final SyncProcessor proc;
    private final String userId;
    private final ChatReader chats;
    private final DiscordServers discord;
    private final PreferencesFile prefs;
    /** What's archived changed: what rests follows at once ({@link ArchiveRest#update}). */
    private final Runnable restChanged;
    /** The last mute rule write queued; guarded by the processor's lock. */
    private CompletableFuture<Void> muteWrites = CompletableFuture.completedFuture(null);

    ChatActions(MatrixCore core, ChatReader chats, DiscordServers discord, PreferencesFile prefs, Runnable restChanged) {
        this.core = core;
        this.client = core.client;
        this.proc = core.proc;
        this.userId = core.userId;
        this.chats = chats;
        this.discord = discord;
        this.prefs = prefs;
        this.restChanged = restChanged;
    }

    /** The last read marker sent for each chat: its receipt type and event ("m.read $e"). */
    private final Map<String, String> lastReadSent = new ConcurrentHashMap<>();

    /**
     * Clears unread state and moves the read marker. Sends a public m.read receipt only when
     * {@link Settings#readReceipts()} is ALWAYS; otherwise a private receipt (m.read.private), which the server keeps to
     * itself: bridges never see it.
     */
    void markRead(String chatId) {
        markRead(chatId, Settings.get().readReceipts() == Preferences.ReadReceipts.ALWAYS, true);
    }

    /**
     * As {@link #markRead(String)}, read in Unichat only: always a private receipt, whatever the setting. For chats the
     * person didn't open ("Load older chats"): a public m.read goes through the bridge, telling the sender and the phone.
     */
    void markReadHere(String chatId) {
        markRead(chatId, false, false);
    }

    /** {@code person}: the person read it ({@link Listener#readHere}), not Unichat for them. */
    private void markRead(String chatId, boolean publicReceipt, boolean person) {
        String receipt = publicReceipt ? "m.read" : "m.read.private";
        String last;
        boolean wasMarked;
        boolean sent;
        synchronized (proc) {
            MatrixRoom r = proc.room(chatId);
            if (r == null) return;
            last = proc.lastEventId(chatId);
            wasMarked = r.chat.markedUnread();
            boolean wasUnread = r.chat.unreadCount() > 0 || r.chat.mentionCount() > 0;
            r.chat.setUnreadCount(0);
            r.chat.setMentionCount(0);
            r.chat.setMarkedUnread(false);
            sent = !wasMarked && !wasUnread && last != null && (receipt + " " + last).equals(lastReadSent.get(chatId));
        }
        if (person) core.fire(l -> l.readHere(chatId)); // read again, as each time: how far is the core's to say
        if (sent) return;
        core.fire(Listener::chatsChanged);
        sendRead(chatId, receipt, last, wasMarked);
    }

    /**
     * Read on another computer as far as {@code messageId} ({@link app.unichat.service.ChatPreferences#markReadUpTo}):
     * while it's the newest message someone else sent here, it gets a private receipt (whatever the setting: a public
     * m.read would tell the sender for the person) and the read marker. Where one came after, nothing is sent: this
     * computer's server counts a chat read whole at any receipt, so the newer one would be read too. Its server is
     * asked just before ({@link #newestOnServer}): one it has that the sync hasn't brought yet leaves it unread; and
     * after, so one that came as the receipt went leaves it marked unread (that mark is the person's like any: it
     * travels, and goes with the next read that reaches as far). The counts go once the receipt went. True when it went
     * (or had) and read nothing after it.
     */
    CompletableFuture<Boolean> markReadUpTo(String chatId, String messageId) {
        String receipt = "m.read.private";
        String sent = receipt + " " + messageId;
        synchronized (proc) {
            MatrixRoom r = proc.room(chatId);
            Message newest = r == null ? null : SyncedMessage.newestIncoming(r.timeline);
            if (newest == null || !newest.id().equals(messageId)) return CompletableFuture.completedFuture(false);
            if (sent.equals(lastReadSent.put(chatId, sent))) return CompletableFuture.completedFuture(true);
        }
        return CompletableFuture.supplyAsync(() -> {
            try {
                if (!newestOnServer(chatId).equals(messageId)) {
                    lastReadSent.remove(chatId, sent); // one came that the sync hasn't brought yet: not read
                    return false;
                }
                post(chatId, receipt, messageId);
            } catch (IOException | RuntimeException e) {
                lastReadSent.remove(chatId, sent); // not there: tried again
                System.err.println("markReadUpTo failed: " + e.getClass().getSimpleName());
                return false;
            }
            boolean past = !newestAfter(chatId, messageId); // one came as it went: read with it there
            boolean unmark = false;
            synchronized (proc) {
                MatrixRoom r = proc.room(chatId);
                if (r != null && past) r.chat.setMarkedUnread(true);
                else if (r != null) {
                    unmark = r.chat.markedUnread(); // marked as one came (above): read as far as all now
                    r.chat.setUnreadCount(0);
                    r.chat.setMentionCount(0);
                    r.chat.setMarkedUnread(false);
                }
            }
            if (unmark) unmarkOnServer(chatId);
            core.fire(Listener::chatsChanged);
            return !past;
        }, core.io);
    }

    /**
     * The newest message someone else sent in {@code chatId} as its server has it now, as this computer shows one
     * ({@link SyncedMessage#newestIncoming}: no edit, no notice of the bridge's that's hidden, none it can't read; "" when
     * none among its newest events): a receipt there reads everything before, so it's asked just before sending one for
     * another computer.
     */
    private String newestOnServer(String chatId) throws IOException {
        JsonNode resp = client.get(CLIENT + "/rooms/" + enc(chatId) + "/messages?dir=b&limit=" + NEWEST_ASKED);
        synchronized (proc) {
            MatrixRoom room = proc.room(chatId);
            if (room == null) return "";
            for (JsonNode e : resp.path("chunk")) {
                if (shownAsTheirs(room, e)) return e.path("event_id").asText();
            }
        }
        return "";
    }

    /**
     * Whether {@code messageId} is still the newest someone else sent in {@code chatId} on its server, just after a
     * receipt there; else the chat is marked unread on it (one that came then was read with it). Unknown: as if it is
     * (the next sync's counts say).
     */
    private boolean newestAfter(String chatId, String messageId) {
        try {
            if (newestOnServer(chatId).equals(messageId)) return true;
        } catch (IOException | RuntimeException e) {
            System.err.println("markReadUpTo not checked after: " + e.getClass().getSimpleName());
            return true;
        }
        try {
            putRoomAccountData(chatId, "m.marked_unread", MatrixClient.JSON.createObjectNode().put("unread", true));
        } catch (IOException | RuntimeException e) {
            System.err.println("markReadUpTo not marked: " + e.getClass().getSimpleName()); // marked here all the same
        }
        return false;
    }

    private void unmarkOnServer(String chatId) {
        try {
            putRoomAccountData(chatId, "m.marked_unread", MatrixClient.JSON.createObjectNode().put("unread", false));
        } catch (IOException | RuntimeException e) {
            System.err.println("markReadUpTo not unmarked: " + e.getClass().getSimpleName());
        }
    }

    /**
     * Whether {@code e} is a message someone else sent that {@code room} shows as one: not an edit nor a reaction (which
     * say so in the clear, encrypted too), nor hidden.
     */
    private boolean shownAsTheirs(MatrixRoom room, JsonNode e) {
        String rel = e.path("content").path("m.relates_to").path("rel_type").asText();
        return !e.has("state_key") && MESSAGES.contains(e.path("type").asText()) && !userId.equals(e.path("sender").asText())
            && !NOT_MESSAGES.contains(rel) && !SendStatusSync.hidden(room, e, userId);
    }

    /** The receipt and read marker at {@code last} (none: no message to put them at) and, {@code unmark}, the mark of unread cleared. */
    private void sendRead(String chatId, String receipt, @Nullable String last, boolean unmark) {
        core.io.execute(() -> {
            try {
                if (last != null) post(chatId, receipt, last);
                if (unmark) putRoomAccountData(chatId, "m.marked_unread", MatrixClient.JSON.createObjectNode().put("unread", false));
            } catch (Exception e) {
                if (last != null) lastReadSent.remove(chatId, receipt + " " + last); // not there: the next one sends it
                System.err.println("markRead failed: " + e);
            }
        });
    }

    /** The receipt and read marker at {@code last}. */
    private void post(String chatId, String receipt, String last) throws IOException {
        ObjectNode body = MatrixClient.JSON.createObjectNode().put("m.fully_read", last);
        body.put(receipt, last);
        client.post(CLIENT + "/rooms/" + enc(chatId) + "/read_markers", body);
        lastReadSent.put(chatId, receipt + " " + last);
    }

    CompletableFuture<Void> setMarkedUnread(String chatId, boolean unread) {
        Chat c = core.chat(chatId);
        if (c == null) return chatNotFound();
        boolean old;
        synchronized (proc) {
            old = c.markedUnread();
            c.setMarkedUnread(unread);
        }
        core.fire(Listener::chatsChanged);
        return core.run(() -> {
            try {
                putRoomAccountData(chatId, "m.marked_unread", MatrixClient.JSON.createObjectNode().put("unread", unread));
            } catch (Exception e) {
                synchronized (proc) {
                    c.setMarkedUnread(old);
                }
                core.fire(Listener::chatsChanged);
                throw e;
            }
        });
    }

    CompletableFuture<Void> setFavorite(String chatId, boolean favorite) {
        return choose(chatId, Flag.FAVORITE, favorite);
    }

    CompletableFuture<Void> setAutoSave(String chatId, boolean mine, Set<app.unichat.model.SaveKind> kinds) {
        return change(chatId, key -> prefs.chooseSaveKinds(key, mine, kinds));
    }

    CompletableFuture<Void> setMediaHidden(String chatId, boolean hidden) {
        return choose(chatId, Flag.MEDIA_HIDDEN, hidden);
    }

    boolean mediaHidden(String chatId) {
        synchronized (proc) {
            MatrixRoom room = proc.room(chatId);
            return room != null && prefs.isOn(proc.prefKey(room), Flag.MEDIA_HIDDEN);
        }
    }

    Set<app.unichat.model.SaveKind> autoSaves(String chatId, boolean mine) {
        synchronized (proc) {
            MatrixRoom room = proc.room(chatId);
            return room == null ? Set.of() : app.unichat.model.SaveKind.savedIn(room.chat, prefs.saveKinds(proc.prefKey(room), mine));
        }
    }

    boolean textsChosen(String chatId) {
        synchronized (proc) {
            MatrixRoom room = proc.room(chatId);
            return room != null && prefs.textsChosen(proc.prefKey(room));
        }
    }

    CompletableFuture<Void> setLowPriority(String chatId, boolean lowPriority) {
        return choose(chatId, Flag.LOW_PRIORITY, lowPriority);
    }

    CompletableFuture<Void> setPinned(String chatId, boolean pinned) {
        return choose(chatId, Flag.PINNED, pinned);
    }

    CompletableFuture<Void> setArchived(String chatId, boolean archived) {
        return carryAlong(chatId, Flag.ARCHIVED, archived);
    }

    CompletableFuture<Void> setMuted(String chatId, boolean muted) {
        return carryAlong(chatId, Flag.MUTED, muted);
    }

    /**
     * Archived or muted, for the chat and a server's channels ({@link SpaceRule}); each on its own. The file takes it
     * right away; a mute's rule follows, and a rule that can't be written doesn't undo the choice, it's retried from
     * {@link #applyMutes}. What rests out of the sync (an archived Discord server and its bridge) follows the archive.
     */
    private CompletableFuture<Void> carryAlong(String chatId, Flag flag, boolean on) {
        List<String> targets = SpaceRule.targets(chats, chatId);
        List<String> found = new ArrayList<>();
        List<CompletableFuture<Void>> writes = new ArrayList<>();
        synchronized (proc) {
            prefs.batch(() -> {
                for (String id : targets) {
                    if (!changeNow(id, key -> prefs.choose(key, flag, on))) continue;
                    found.add(id);
                    if (flag == Flag.MUTED) writes.add(queueMuteWrite(id, on));
                }
            });
        }
        if (found.isEmpty()) return chatNotFound();
        core.fire(Listener::chatsChanged);
        if (flag == Flag.ARCHIVED) restChanged.run();
        return CompletableFuture.allOf(writes.toArray(new CompletableFuture<?>[0]));
    }

    /**
     * Arrived inside an archived (or muted) server: archived (or muted) like its siblings, as a rule and not a choice.
     * What the person chose stays, however often this runs (every start), and the phone can still change the rest.
     * {@link #applyMutes} writes a mute's rule. A chat that stays out of the archive doesn't pause its Discord server
     * ({@link ArchiveRest} decides).
     */
    void followServer(List<String> chatIds, Flag flag) {
        if (chatIds.isEmpty()) return;
        Set<String> targets = new LinkedHashSet<>();
        for (String id : chatIds) targets.addAll(SpaceRule.targets(chats, id));
        synchronized (proc) {
            prefs.batch(() -> {
                for (String id : targets) changeNow(id, key -> prefs.follow(key, flag, true));
            });
        }
        core.fire(Listener::chatsChanged);
        if (flag == Flag.ARCHIVED) restChanged.run();
    }

    /**
     * Writes the rules that differ from the file; a room with a write under way or waiting to retry stays out. Discord
     * servers whose pause failed are tried again too.
     */
    void applyMutes() {
        synchronized (proc) {
            proc.mutesToApply().forEach((id, on) -> { var _ = queueMuteWrite(id, on); });
        }
        var _ = discord.retryGuildPauses(Instant.now());
    }

    /**
     * Mute writes go one at a time, in order, so a room's last choice is the one that stays and thousands of rooms
     * (a new installation) don't each take a thread. Caller holds the processor's lock.
     */
    private CompletableFuture<Void> queueMuteWrite(String chatId, boolean muted) {
        proc.muteWriteStarted(chatId);
        muteWrites = muteWrites.thenRunAsync(() -> writeMuteRule(chatId, muted), core.io);
        return muteWrites;
    }

    /** The queue of mute writes as it stands: done when those are. */
    CompletableFuture<Void> muteWritesDone() {
        synchronized (proc) {
            return muteWrites;
        }
    }

    /** Never throws: a failure is retried later, and the queue must go on. */
    private void writeMuteRule(String chatId, boolean muted) {
        boolean ok = false;
        try {
            String rule = CLIENT + "/pushrules/global/room/" + enc(chatId);
            if (muted) {
                ObjectNode body = MatrixClient.JSON.createObjectNode();
                body.putArray("actions");
                client.put(rule, body);
            } else {
                deleteIgnoringMissing(rule);
                deleteIgnoringMissing(CLIENT + "/pushrules/global/override/" + enc(chatId));
            }
            ok = true;
        } catch (Exception e) {
            System.err.println("Could not write the mute rule, will retry: " + e);
        } finally {
            synchronized (proc) {
                proc.muteWriteFinished(chatId, muted, ok, Instant.now());
            }
        }
    }

    private void deleteIgnoringMissing(String path) throws IOException {
        try {
            client.delete(path);
        } catch (MatrixException e) {
            if (e.status() != 404) throw e;
        }
    }

    CompletableFuture<Void> setReminder(String chatId, @Nullable Instant at) {
        return change(chatId, key -> prefs.chooseReminder(key, at));
    }

    private CompletableFuture<Void> choose(String chatId, Flag flag, boolean value) {
        return change(chatId, key -> prefs.choose(key, flag, value));
    }

    /** A preference changes in the file only: applied to the chat at once, nothing to wait for. */
    private CompletableFuture<Void> change(String chatId, Consumer<String> edit) {
        boolean found;
        synchronized (proc) {
            found = changeNow(chatId, edit);
        }
        if (!found) return chatNotFound();
        core.fire(Listener::chatsChanged);
        return CompletableFuture.completedFuture(null);
    }

    /** Caller holds the processor's lock. False if there's no such chat. */
    private boolean changeNow(String chatId, Consumer<String> edit) {
        MatrixRoom room = proc.room(chatId);
        if (room == null) return false;
        edit.accept(proc.prefKey(room));
        proc.showPreferences(room);
        return true;
    }

    private static CompletableFuture<Void> chatNotFound() {
        return CompletableFuture.failedFuture(new MatrixException(0, null, I18n.t("error.chatNotFound")));
    }

    CompletableFuture<Void> joinChat(String roomId) {
        return core.run(() -> client.join(roomId));
    }

    CompletableFuture<Map<String, String>> spaceNames(String spaceId) {
        return core.call(() -> {
            JsonNode r = client.get("/_matrix/client/v1/rooms/" + enc(spaceId) + "/hierarchy?max_depth=1&limit=100");
            Map<String, String> names = new java.util.LinkedHashMap<>();
            for (JsonNode room : r.path("rooms")) {
                String id = room.path("room_id").asText("");
                String name = room.path("name").asText("");
                if (name.isBlank()) name = room.path("canonical_alias").asText("");
                if (!id.equals(spaceId) && !name.isBlank()) names.put(id, name);
            }
            return names;
        });
    }

    CompletableFuture<Void> leaveChat(String chatId) {
        return core.run(() -> {
            client.post(CLIENT + "/rooms/" + enc(chatId) + "/leave", null);
            try {
                client.post(CLIENT + "/rooms/" + enc(chatId) + "/forget", null);
            } catch (Exception ignored) {
                // forgetting is optional
            }
            synchronized (proc) {
                proc.removeRoom(chatId);
            }
            core.fire(Listener::chatsChanged);
            core.fire(Listener::accountsChanged);
        });
    }

    private void putRoomAccountData(String chatId, String type, ObjectNode content) throws IOException {
        client.put(CLIENT + "/user/" + enc(userId) + "/rooms/" + enc(chatId) + "/account_data/" + enc(type), content);
    }

    /** When each chat's typing was last heard: typing whose end never comes goes after a while. */
    private final app.unichat.service.TypingTimeout typing = new app.unichat.service.TypingTimeout();

    /** The server said who types in these chats, now. */
    void typingHeard(java.util.Collection<String> chatIds) {
        typing.heard(chatIds, Instant.now());
    }

    /** Typing whose end the server never said goes after a while ({@link app.unichat.service.TypingTimeout}). */
    void endUnsaidTyping() {
        boolean ended;
        synchronized (proc) {
            List<Chat> all = new ArrayList<>();
            for (MatrixRoom r : proc.rooms()) all.add(r.chat);
            ended = typing.expire(all, Instant.now());
        }
        if (ended) core.fire(Listener::chatsChanged);
    }

    void checkReminders() {
        if (!core.initialSyncDone) return;
        Instant now = Instant.now();
        List<Chat> due = new ArrayList<>();
        synchronized (proc) {
            for (MatrixRoom r : proc.rooms()) {
                Instant at = r.chat.reminderAt();
                if (at != null && !at.isAfter(now)) due.add(r.chat);
            }
        }
        for (Chat c : due) {
            setReminder(c.id(), null).exceptionally(e -> null);
            core.fire(l -> l.reminderDue(c));
        }
    }
}
