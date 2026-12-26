package app.unichat.wire;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** docs/PROTOCOL.md keeps step with the roles a window's list is drawn from: each of their calls is described there. */
class ProtocolDocTest {
    /** The list's roles, by the name they're served under. */
    private static final Map<String, Class<?>> LIST_ROLES = Map.of(
            CoreRoles.CHAT_LIST, app.unichat.api.ChatList.class,
            CoreRoles.NEW_CHAT, app.unichat.api.NewChat.class,
            CoreRoles.LOAD_OLDER, app.unichat.api.LoadOlderChats.class,
            CoreRoles.BARS, app.unichat.api.Bars.class);

    @Test
    void everyCallOfTheListsRolesIsDescribed() throws IOException {
        String doc = Files.readString(Path.of("docs/PROTOCOL.md"), StandardCharsets.UTF_8);
        Set<String> missing = new TreeSet<>();
        LIST_ROLES.forEach((role, type) -> Arrays.stream(type.getMethods())
                .filter(m -> !Modifier.isStatic(m.getModifiers()) && m.getDeclaringClass() == type)
                .map(Method::getName)
                .filter(name -> !doc.contains(role + "_" + name))
                .forEach(name -> missing.add(role + "_" + name)));
        assertEquals(Set.of(), missing, "described nowhere in docs/PROTOCOL.md");
    }
}
