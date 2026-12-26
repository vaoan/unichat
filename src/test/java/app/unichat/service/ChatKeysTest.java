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

    @Test
    void aKeyIsReadAsWhatItIsWithoutMakingItAgain() {
        assertTrue(ChatKeys.is(ChatKeys.of("discord", "123", "!r:a"), "discord", "123", "!r:a"));
        assertTrue(ChatKeys.is(ChatKeys.of(null, "123", "!r:a"), null, "123", "!r:a"));
        assertFalse(ChatKeys.is("discord:1234", "discord", "123", "!r:a"));
        assertFalse(ChatKeys.is("discord:123", "whatsapp", "123", "!r:a"));
        assertFalse(ChatKeys.is("discord;123", "discord", "123", "!r:a"));
        assertFalse(ChatKeys.is("matrix:!r:a", "discord", "123", "!r:a"), "the bridge's ids arrived: a new key");
        assertFalse(ChatKeys.is("discord:123", null, null, "!r:a"));
        assertFalse(ChatKeys.is("matrix:!r:b", null, null, "!r:a"));
    }
}
