package app.unichat.service;

import app.unichat.model.Message;
import app.unichat.model.MessageType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;

/**
 * A message as every one of the person's computers knows it, since each computer's server gives it another id: when
 * it was sent, as the network stamped it, nothing of what it says (an edit or a deletion that one computer has and
 * the other not yet never makes it another; two sent at the same millisecond are read together). The pins keep what it
 * said on one line ({@link #line}, {@link PinnedMessages#same}).
 *
 * @param at when it was sent, in milliseconds
 */
public record SyncedMessage(long at) {
    /** How much of a message its line keeps (what a pin's bar shows): one line of it. */
    static final int MAX_PREVIEW = 200;

    static SyncedMessage of(Message m) {
        return new SyncedMessage(m.timestamp().toEpochMilli());
    }

    /** What {@code m} said, on one line, as every computer shows it. */
    static String line(Message m) {
        String text = m.preview();
        String s = text == null ? "" : text.strip().replaceAll("\\s+", " ");
        return app.unichat.support.Lines.cut(s, MAX_PREVIEW);
    }

    /** Whether {@code m} is the message sent at {@code sent} that said {@code line} ({@link #line}). */
    static boolean same(Message m, Instant sent, String line) {
        return sent.equals(m.timestamp()) && line(m).equals(line);
    }

    /**
     * The newest message someone else sent among {@code loaded} (oldest first), never a system one (a name changed):
     * what a chat's unread count counts, stamped with the network's time on every computer (one of mine, with its own
     * server's clock); null when there's none.
     */
    public static @Nullable Message newestIncoming(List<Message> loaded) {
        for (int i = loaded.size() - 1; i >= 0; i--) {
            Message m = loaded.get(i);
            if (!m.outgoing() && m.type() != MessageType.SYSTEM) return m;
        }
        return null;
    }

    /**
     * What the cloud's {@code v} names; null when it names nothing, or a time later than a day from now (anyone may
     * write the account: never trusted).
     */
    static @Nullable SyncedMessage read(@Nullable JsonNode v) {
        if (v == null || !v.path("at").canConvertToExactIntegral()) return null;
        long at = v.path("at").asLong();
        return at > 0 && at <= app.unichat.support.OtherClocks.latest().toEpochMilli() ? new SyncedMessage(at) : null;
    }

    JsonNode json() {
        return JsonNodeFactory.instance.objectNode().put("at", at);
    }

    Instant sent() {
        return Instant.ofEpochMilli(at);
    }

    /** The later of this and {@code other}. */
    SyncedMessage later(SyncedMessage other) {
        return other.at > at ? other : this;
    }

    /** This message among {@code loaded} (oldest first), else the newest sent before it; null when none is loaded. */
    @Nullable Message in(List<Message> loaded) {
        @Nullable Message before = null;
        for (Message m : loaded) {
            long sent = m.timestamp().toEpochMilli();
            if (m.type() == MessageType.SYSTEM) continue; // a name changed: never a place
            if (sent == at) return m;
            if (sent < at) before = m;
        }
        return before;
    }
}
