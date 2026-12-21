package app.unichat.wire;

import app.unichat.service.MockChatService;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A web window gets the chats and the texts, and nothing else of the core: no settings, secrets, programs or files. */
class CoreRolesTest {
    @Test
    void theWebWindowsRolesAreTheChatsAndTheTexts() {
        var roles = CoreRoles.web(new MockChatService());
        assertEquals(Set.of(CoreRoles.CHAT, CoreRoles.TEXTS), roles.keySet());
        assertEquals(ChatWindow.class, app.unichat.Present.of(roles.get(CoreRoles.CHAT)).type());
    }

    @Test
    void itsChatsCanBeReadAndWrittenToButNoFileSent() {
        Set<String> methods = new java.util.TreeSet<>();
        for (var m : ChatWindow.class.getMethods()) if (!java.lang.reflect.Modifier.isStatic(m.getModifiers())) methods.add(m.getName());
        assertEquals(Set.of("chats", "chat", "messages", "sendText", "addListener", "removeListener", "myDisplayName"), methods);
        assertFalse(methods.contains("sendFile"));
        assertTrue(methods.contains("sendText"));
    }
}
