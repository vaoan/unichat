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

    /**
     * Every callback the window hands the core is let go someday: by a remove, by the next "on…", or when the future
     * its call answers ends. One that isn't (a job's "done") stays on both sides for good, and past the limit nothing
     * more registers. Read over every role and every role they hand out.
     */
    @Test
    void everyCallbackTheWindowHandsOverIsLetGoSomeday() {
        java.util.List<String> kept = new java.util.ArrayList<>();
        java.util.Deque<Class<?>> types = new java.util.ArrayDeque<>();
        Set<Class<?>> seen = new java.util.HashSet<>();
        CoreRoles.full(new MockChatService(), null).values().forEach(r -> types.add(r.type()));
        while (!types.isEmpty()) {
            Class<?> type = types.pop();
            if (!seen.add(type)) continue;
            for (var m : type.getMethods()) {
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers())) continue;
                if (WireJson.staysThere(m.getReturnType())) types.add(m.getReturnType());
                boolean takesOne = java.util.Arrays.stream(m.getParameterTypes()).anyMatch(t -> WireJson.staysThere(t) && !WireMethods.answers(t)); // one that answers is only ever a role given back
                boolean letGo = m.getName().startsWith("add") || WireMethods.lets(m.getName()) || WireMethods.places(m)
                        || java.util.concurrent.CompletableFuture.class.isAssignableFrom(m.getReturnType());
                if (takesOne && !letGo) kept.add(type.getSimpleName() + "." + m.getName());
            }
        }
        assertEquals(java.util.List.of(), kept);
    }
}
