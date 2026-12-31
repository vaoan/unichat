package app.unichat.wire;

import app.unichat.api.BrowserSignIn;
import app.unichat.api.Preferences;
import app.unichat.api.TelegramApiKeys;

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
            // And the typed setter of that command: a page set it, chose "own command", and the next voice note ran it.
            Preferences.class, Set.of("getString", "set", "clear", "getBool", "setBool", "getInt", "getEnum", "getDouble",
                    "dir", "cacheDir", "setSttCommand"),
            // Starts the program it's given: the core chooses its browser itself (chromeFor). The others give the person's
            // cookies, for any site a window names, or where the core finds a browser: a sign-in keeps them in the core.
            BrowserSignIn.class, Set.of("chrome", "findSessions", "fromCookieTxt", "chromeFor", "installedChrome"),
            // The key itself: a window shows whether it is saved and what's wrong with it, never the key.
            TelegramApiKeys.class, Set.of("apiHash"),
            // Writes into a folder by its handle: a page holds handles to folders (the AI's, the saving one) the person
            // never chose for a capture. Its folder-less twin writes only into the core's own.
            app.unichat.api.Forwards.class, Set.of("saveCapture"),
            // A sticker, a GIF or a forward as they're given, and a file fetched from any address: a window sends through
            // its picks and forwards, which keep to what the core gave and to chats that take them.
            app.unichat.service.ChatMessaging.class, Set.of("sendSticker", "sendGif", "forward"),
            app.unichat.api.GifSearching.class, Set.of("download"),
            // The core's own wiring of Telegram between the person's computers: whoever set it would choose which login
            // tokens this computer accepts and where its own go. A login step left for the person, and what the person typed
            // at a step, stay in the core's own sign-in: a window would read a live login or write the kept password.
            app.unichat.service.SignsInShared.class, Set.of("handOver", "leftAt", "leftGone", "answered"),
            // A read from the person's other computer: the core's cloud takes it in itself; a window reads a chat as the
            // person does (markRead), never as if another computer had.
            app.unichat.service.ChatPreferences.class, Set.of("markReadUpTo"));

    private NeverServed() {}

    /** Whether {@code m}, called on {@code role}, is never served to such a window. */
    static boolean to(Class<?> role, Method m) {
        for (Map.Entry<Class<?>, Set<String>> e : LEFT_OUT.entrySet()) {
            if (e.getKey().isAssignableFrom(role) && e.getValue().contains(m.getName())) return true;
        }
        return false;
    }
}
