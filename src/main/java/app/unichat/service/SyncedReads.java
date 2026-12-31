package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Message;
import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How far the person read each chat, as the cloud carries it to their other computers (receipts are each computer's
 * own server's): by the chat's key ({@link SyncedChats}), the newest message someone else sent ({@link SyncedMessage}:
 * one of theirs carries the network's time on every computer, one of mine its own server's clock) when the person read
 * it here ({@link ChatService.Listener#readHere}), or as it came from another computer; only ever moving forward
 * ({@link SyncedMessage#later}), and never a removal. Not what the server says is read (a read on the phone reaches
 * every computer by itself).
 *
 * <p>One that came is read here privately ({@link ChatService#markReadUpTo}), only in a chat with something unread
 * (counted, or marked: as one came while its receipt went) and only when its very message is the newest someone sent here: what came after it is never read for the
 * person, and one whose message isn't here yet is read when it comes ({@link ChatService.Listener#messagesChanged}), unless
 * one after it comes first (a time alone, which anyone writing the account could set, would read whatever came by then).
 */
public final class SyncedReads {
    /**
     * How far after this computer's clock a read's message may have been sent (its sender's clock ahead): one later
     * was sent by no one yet, and held it would stop every read after it from travelling.
     */
    static final Duration SKEW = Duration.ofMinutes(5);
    private final ChatService svc;
    private final SyncedChats chats;
    /** How far each chat was read, by key: here this session, or as it came from another computer. */
    private final Map<String, SyncedMessage> read = new ConcurrentHashMap<>();
    /** What came from another computer, by room, still to be read here: its message isn't here yet. */
    private final Map<String, SyncedMessage> toRead = new ConcurrentHashMap<>();

    public SyncedReads(ChatService svc) {
        this.svc = svc;
        this.chats = new SyncedChats(svc);
        svc.addListener(new ChatService.Listener() {
            @Override public void readHere(String chatId) { readHereNow(chatId); }

            @Override public void messagesChanged(String chatId) {
                SyncedMessage there = toRead.get(chatId);
                if (there != null) readUpTo(chatId, there);
            }
        });
    }

    /** How far each chat was read, by key; null until the chats are in. */
    public @Nullable Map<String, JsonNode> here() {
        if (chats.byKey() == null) return null;
        Map<String, JsonNode> out = new TreeMap<>();
        read.forEach((key, m) -> out.put(key, m.json()));
        return out;
    }

    /** Whether this computer holds how far that chat was read (else nothing is said of it). Never a removal: none is made. */
    public boolean knows(String key) {
        return read.containsKey(key);
    }

    /**
     * Each that came taken as it came, unless what's held is later (it then goes up, and the other takes it): each
     * computer ends holding the latest, whatever it has loaded. Read here as far, where it can be. Whether any was.
     */
    public boolean adopt(Map<String, @Nullable JsonNode> changes) {
        Map<String, Chat> byKey = chats.byKey();
        if (byKey == null) return false;
        boolean any = false;
        for (var e : changes.entrySet()) {
            SyncedMessage there = SyncedMessage.read(e.getValue());
            Chat c = byKey.get(e.getKey());
            if (there == null || c == null || unsent(there)) continue;
            if (!read.merge(e.getKey(), there, SyncedMessage::later).equals(there)) continue; // read further here meanwhile
            any |= readUpTo(c.id(), there);
        }
        return any;
    }

    /**
     * {@code chatId} read here as far as {@code there}, only once its very message is the newest someone sent here
     * (one after it isn't read; a time alone, which anyone writing the account could set, would read whatever came by
     * then); kept for when its message comes, until one after it does. Whether it was read.
     */
    private boolean readUpTo(String chatId, SyncedMessage there) {
        Message newest = SyncedMessage.newestIncoming(svc.messages(chatId));
        SyncedMessage here = newest == null ? null : SyncedMessage.of(newest);
        if (newest == null || here == null || there.at() > here.at()) {
            toRead.put(chatId, there); // not here yet
            return false;
        }
        toRead.remove(chatId, there);
        Chat c = svc.chat(chatId);
        if (!here.equals(there) || c == null || (!c.isUnread() && c.mentionCount() == 0)) return false;
        var _ = svc.markReadUpTo(chatId, newest.id()).thenAccept(sent -> {
            if (!sent) toRead.putIfAbsent(chatId, there); // not sent: tried again when the chat's messages change
        });
        return true;
    }

    /** The person read {@code chatId} here: as far as its newest message someone sent, unless that's behind what's held. */
    private void readHereNow(String chatId) {
        toRead.remove(chatId);
        Chat c = svc.chat(chatId);
        String key = c == null ? null : c.prefKey();
        Message newest = key == null ? null : SyncedMessage.newestIncoming(svc.messages(chatId));
        if (key == null || newest == null || unsent(SyncedMessage.of(newest))) return;
        read.merge(key, SyncedMessage.of(newest), SyncedMessage::later);
    }

    /** Whether {@code m} says it was sent later than anyone could have yet: held by none, so every computer agrees. */
    private static boolean unsent(SyncedMessage m) {
        return m.sent().isAfter(Instant.now().plus(SKEW));
    }
}
