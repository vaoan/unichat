package app.unichat.service;

import app.unichat.model.Chat;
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
 * A message as every one of the person's computers knows it, for what the cloud carries of where a chat is read: when
 * it was sent and a hash of what it said (as the pins know one, {@link PinnedMessages#same}), since each computer's
 * server gives it another id. Only the hash travels, never what it said.
 *
 * @param at   when it was sent, in milliseconds
 * @param said the first {@link #SAID} hex digits of the SHA-256 of its preview on one line
 */
record SyncedMessage(long at, String said) {
    static final int SAID = 16;
    private static final Pattern HEX = Pattern.compile("[0-9a-f]{" + SAID + "}");

    static SyncedMessage of(Message m) {
        return new SyncedMessage(m.timestamp().toEpochMilli(), said(m.preview()));
    }

    /** {@code c}'s newest message, as its list row has it. */
    static SyncedMessage newestOf(Chat c) {
        return new SyncedMessage(c.lastActivity().toEpochMilli(), said(c.lastPreview()));
    }

    /** What the cloud's {@code v} names; null when it names nothing (anyone may write the account: never trusted). */
    static @Nullable SyncedMessage read(@Nullable JsonNode v) {
        if (v == null || !v.path("at").canConvertToExactIntegral() || !v.path("said").isTextual()) return null;
        long at = v.path("at").asLong();
        String said = v.path("said").asText();
        return at > 0 && HEX.matcher(said).matches() ? new SyncedMessage(at, said) : null;
    }

    JsonNode json() {
        return JsonNodeFactory.instance.objectNode().put("at", at).put("said", said);
    }

    Instant sent() {
        return Instant.ofEpochMilli(at);
    }

    /** Whether {@code m} is this message. */
    boolean names(Message m) {
        return m.timestamp().toEpochMilli() == at && said(m.preview()).equals(said);
    }

    /** Whether {@code other} is this one or came before it: read when this one is (one at the same moment must say the same). */
    boolean covers(SyncedMessage other) {
        return other.at < at || (other.at == at && other.said.equals(said));
    }

    /** This message among {@code loaded} (oldest first), else the newest sent before it; null when none is loaded. */
    @Nullable Message in(List<Message> loaded) {
        @Nullable Message before = null;
        for (Message m : loaded) {
            if (names(m)) return m;
            if (m.type() != MessageType.SYSTEM && covers(of(m))) before = m;
        }
        return before;
    }

    private static String said(@Nullable String preview) {
        return Hashes.sha256(PinnedMessages.oneLine(preview == null ? "" : preview)).substring(0, SAID);
    }
}
