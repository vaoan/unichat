package app.unichat.service;

import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.support.Hashes;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.regex.Pattern;

/**
 * A message as every one of the person's computers knows it, since each computer's server gives it another id: when
 * it was sent and what it says. The pins keep what it said on one line ({@link #line}, {@link PinnedMessages#same});
 * what the cloud carries of where a chat is read keeps only a hash of what it says ({@link #says}), never the text.
 *
 * @param at   when it was sent, in milliseconds
 * @param said the first {@link #SAID} hex digits of the SHA-256 of what it says
 */
public record SyncedMessage(long at, String said) {
    static final int SAID = 16;
    /** How much of a message its line keeps (what a pin's bar shows): one line of it. */
    static final int MAX_PREVIEW = 200;
    private static final Pattern HEX = Pattern.compile("[0-9a-f]{" + SAID + "}");

    static SyncedMessage of(Message m) {
        return new SyncedMessage(m.timestamp().toEpochMilli(), Hashes.sha256(says(m)).substring(0, SAID));
    }

    /**
     * What {@code m} says, the same on every computer whatever language each shows it in (its line, {@link #line}, is
     * in this one's): its kind, text and file's name, or that it was deleted.
     */
    private static String says(Message m) {
        if (m.deleted()) return "deleted";
        return m.type() + "\n" + m.body().strip().replaceAll("\\s+", " ") + "\n" + java.util.Objects.toString(m.fileName(), "");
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
        if (v == null || !v.path("at").canConvertToExactIntegral() || !v.path("said").isTextual()) return null;
        long at = v.path("at").asLong();
        String said = v.path("said").asText();
        boolean likely = at > 0 && at <= app.unichat.support.OtherClocks.latest().toEpochMilli();
        return likely && HEX.matcher(said).matches() ? new SyncedMessage(at, said) : null;
    }

    JsonNode json() {
        return JsonNodeFactory.instance.objectNode().put("at", at).put("said", said);
    }

    Instant sent() {
        return Instant.ofEpochMilli(at);
    }

    /** Whether {@code m} is this message. */
    boolean names(Message m) {
        return equals(of(m));
    }

    /**
     * The later of this and {@code other}, as every computer orders them: by when they were sent, then by what they
     * say's hash (at the same moment, any order every computer agrees on, so two never take each other's in turn).
     */
    SyncedMessage later(SyncedMessage other) {
        return other.at > at || (other.at == at && other.said.compareTo(said) > 0) ? other : this;
    }

    /** Whether {@code other} is this one or came before it: read when this one is (one at the same moment must say the same). */
    boolean covers(SyncedMessage other) {
        return other.at < at || (other.at == at && other.said.equals(said));
    }

    /** This message among {@code loaded} (oldest first), else the newest sent before it; null when none is loaded. */
    @Nullable Message in(List<Message> loaded) {
        @Nullable Message before = null;
        for (Message m : loaded) {
            SyncedMessage it = of(m); // hashed once
            if (equals(it)) return m;
            if (m.type() != MessageType.SYSTEM && covers(it)) before = m;
        }
        return before;
    }
}
