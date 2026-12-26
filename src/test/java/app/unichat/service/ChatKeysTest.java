package app.unichat.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatKeysTest {
    @Test
    void aBridgedChatIsItsProtocolAndChannel() {
        assertEquals("discord:123", ChatKeys.texts("discord", "123", null, "!r:a"));
    }

    @Test
    void aSplitPortalAddsItsReceiver() {
        assertEquals("whatsapp:573001@s.whatsapp.net/573009", ChatKeys.texts("whatsapp", "573001@s.whatsapp.net", "573009", "!r:a"));
        assertEquals("discord:123", ChatKeys.texts("discord", "123", " ", "!r:a"), "a blank receiver says nothing");
    }

    @Test
    void aChatWithNoBridgeKeepsItsRoomId() {
        assertEquals("!r:a", ChatKeys.texts(null, null, null, "!r:a"));
        assertEquals("!r:a", ChatKeys.texts(" ", "123", "573009", "!r:a"), "a blank protocol");
        assertEquals("!r:a", ChatKeys.texts("discord", "", "573009", "!r:a"), "a blank channel");
    }

    @Test
    void theSameChatOnTwoServersHasOneKey() {
        assertEquals(ChatKeys.texts("whatsapp", "573001@s.whatsapp.net", "573009", "!a:one"),
                ChatKeys.texts("whatsapp", "573001@s.whatsapp.net", "573009", "!b:two"));
    }

}
