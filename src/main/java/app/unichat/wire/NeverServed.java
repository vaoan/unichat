package app.unichat.wire;

import app.unichat.api.BrowserSignIn;
import app.unichat.api.Preferences;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.Set;

/**
 * Generic methods no window that isn't on this disk is ever served, nor sees in the contract: each would let whoever
 * holds the token do more than the person could through Unichat. The Java window still calls them (it says
 * {@code paths}) until it has moved off them.
 */
final class NeverServed {
    /** By role, the methods left out, each for its reason. */
    private static final Map<Class<?>, Set<String>> LEFT_OUT = Map.of(
            // A setting by its key: one is a command the core runs (stt.command), another a secret (matrix.accessToken).
            // The typed getters and setters stay; so do the core's own folders, which a window has no use for.
            Preferences.class, Set.of("getString", "set", "clear", "getBool", "setBool", "getInt", "getEnum", "getDouble",
                    "dir", "cacheDir"),
            // Starts the program it's given: the core chooses its browser itself (chromeFor).
            BrowserSignIn.class, Set.of("chrome"));

    private NeverServed() {}

    /** Whether {@code m}, called on {@code role}, is never served to such a window. */
    static boolean to(Class<?> role, Method m) {
        for (Map.Entry<Class<?>, Set<String>> e : LEFT_OUT.entrySet()) {
            if (e.getKey().isAssignableFrom(role) && e.getValue().contains(m.getName())) return true;
        }
        return false;
    }
}
