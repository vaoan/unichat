package app.unichat.wire;

import app.unichat.model.Chat;
import app.unichat.model.Member;
import app.unichat.model.Message;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A window's copy of a chat or message is as unmodifiable as the core's, in the order the core had it. Jackson writes
 * the model's fields directly, past the setters that copy them: a window's chat held an {@code ArrayList} of members
 * and a {@code HashSet} of names typing (changeable through {@code typing()}, and out of the order the screen names
 * them in), a message a {@code LinkedHashMap} of {@code HashSet}s of reactions.
 */
class ModelCollectionsOverTheWireTest {
    private final ObjectMapper wire = WireJson.mapper();

    @Test
    void aChatsMembersAndTypingComeUnmodifiableAndInOrder() throws Exception {
        Chat c = new Chat("!c");
        c.setMembers(List.of(new Member("@b", "Bea", null), new Member("@a", "Ana", null)));
        List<String> names = List.of("Zoe", "Ana", "Mia", "Bea", "Leo", "Iván", "Teo", "Eva", "Uma", "Gil");
        c.setTyping(new LinkedHashSet<>(names));
        Chat copy = wire.readValue(wire.writeValueAsString(c), Chat.class);
        assertEquals(List.of("Zoe", "Ana", "Mia", "Bea", "Leo", "Iván", "Teo", "Eva", "Uma", "Gil"), List.copyOf(copy.typing()),
                "in the order they're named on screen");
        assertEquals(List.of("@b", "@a"), copy.members().stream().map(Member::id).toList());
        assertThrows(UnsupportedOperationException.class, () -> copy.typing().add("Ema"));
        assertThrows(UnsupportedOperationException.class, () -> copy.members().clear());
    }

    @Test
    void aMessagesReactionsComeUnmodifiableAllThrough() throws Exception {
        Message m = new Message("$1", "!c", "@a", "Ana", false, Instant.EPOCH);
        m.addReaction("👍", "@b");
        m.addReaction("👍", "@a");
        m.addReaction("❤️", "@c");
        Message copy = wire.readValue(wire.writeValueAsString(m), Message.class);
        assertEquals(List.of("👍", "❤️"), List.copyOf(copy.reactions().keySet()));
        Set<String> thumbs = copy.reactions().get("👍");
        assertEquals(List.of("@b", "@a"), List.copyOf(java.util.Objects.requireNonNull(thumbs)));
        assertThrows(UnsupportedOperationException.class, () -> copy.reactions().remove("👍"));
        assertThrows(UnsupportedOperationException.class, () -> thumbs.add("@d"));
    }
}
