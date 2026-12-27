package app.unichat.wire;

import app.unichat.model.Message;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A stranger's HTML never crosses to a window: it gets the core's tree of it ({@code Timeline.Content}), never the HTML. */
class MessageOverTheWireTest {
    @Test
    void aMessagesHtmlStaysInTheCore() throws Exception {
        Message m = new Message("$1", "!c", "@a", "Ana", false, Instant.EPOCH);
        m.setBody("hola");
        m.setHtml("<img src=x onerror=alert(1)>hola");
        ObjectMapper wire = WireJson.mapper();
        JsonNode sent = wire.readTree(wire.writeValueAsString(m));
        assertFalse(sent.has("html"), sent.toString());
        assertEquals("hola", sent.path("body").asText());
        assertNull(wire.readValue(wire.writeValueAsString(m), Message.class).html());
    }

    @Test
    void theContractNamesNoHtmlOfAMessage() throws Exception {
        JsonNode message = new ObjectMapper().readTree(Files.readString(Path.of(Contract.FILE))).path("$defs").path("Message");
        assertTrue(message.path("properties").has("body"), "the contract's Message is there");
        assertFalse(message.path("properties").has("html"), "a window is never told a message's HTML");
    }
}
