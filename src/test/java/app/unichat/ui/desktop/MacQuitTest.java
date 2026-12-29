package app.unichat.ui.desktop;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MacQuit's handler stands in for JavaFX's own on macOS: whatever it doesn't override, JavaFX's original never hears
 * (the handler's methods aren't abstract, so a new one in a JavaFX update compiles and goes nowhere).
 */
class MacQuitTest {
    /** By name: JavaFX's internal glass API, read only to compare (MacQuit's comment says why it's used at all). */
    private static final String HANDLER = "com.sun.glass.ui.Application$EventHandler";

    @Test
    void itsHandlerForwardsEveryOneJavaFxsHas() throws Exception {
        Class<?> handler = Class.forName(HANDLER);
        Class<?> ours = Class.forName(MacQuit.class.getName() + "$1");
        assertEquals(handler, ours.getSuperclass(), "MacQuit's handler is the one anonymous class it has");
        List<String> missing = new ArrayList<>();
        for (Method m : handler.getDeclaredMethods()) {
            int mod = m.getModifiers();
            if (Modifier.isStatic(mod) || Modifier.isPrivate(mod) || Modifier.isFinal(mod) || m.isSynthetic()) continue;
            boolean has = Arrays.stream(ours.getDeclaredMethods())
                    .anyMatch(o -> o.getName().equals(m.getName()) && Arrays.equals(o.getParameterTypes(), m.getParameterTypes()));
            if (!has) missing.add(m.getName());
        }
        assertTrue(missing.isEmpty(), "JavaFX's handler has these MacQuit doesn't pass on: " + missing);
    }
}
