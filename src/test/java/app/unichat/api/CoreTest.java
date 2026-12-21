package app.unichat.api;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Each role the window asks {@link Core} for is the one the app set, and there is always one. */
class CoreTest {
    @Test
    void eachRoleSetIsTheOneGiven() throws Exception {
        for (Method get : Core.class.getMethods()) {
            if (!Modifier.isStatic(get.getModifiers()) || get.getParameterCount() != 0 || get.getDeclaringClass() != Core.class) continue;
            Object was = get.invoke(null);
            assertNotNull(was, get.getName());
            Method use = Core.class.getMethod("use", get.getReturnType());
            try {
                Object none = noneOf(get.getReturnType());
                use.invoke(null, none);
                assertSame(none, get.invoke(null), get.getName());
            } finally {
                use.invoke(null, was);
            }
        }
    }

    /** The role's harmless one: its NONE, or preferences kept in memory. */
    private static Object noneOf(Class<?> role) throws ReflectiveOperationException {
        if (role == Preferences.class) return new MemoryPreferences(java.nio.file.Path.of("x"));
        return role.getField("NONE").get(null);
    }
}
