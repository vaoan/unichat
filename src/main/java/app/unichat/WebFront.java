package app.unichat;

import app.unichat.wire.CoreRoles;
import app.unichat.wire.WireServer;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Another window on the same core, asked for with {@code --web-front}: a page in the browser that speaks the protocol
 * ({@code app.unichat.wire}) and gets every role a window gets ({@link CoreRoles#window}). Its address carries a one-time code after
 * {@code #}, never the token: the page trades it for the token once, so an address the browser or the system keeps
 * lets nobody in.
 */
final class WebFront {
    static final String FLAG = "unichat.webFront";
    static final String ARGUMENT = "--web-front";
    private static final String PAGE = "app/unichat/wire/web";
    /** Long enough for the browser to open; past it the address lets nobody in. */
    static final java.time.Duration CODE_VALID = java.time.Duration.ofMinutes(1);

    private WebFront() {}

    /** {@link #ARGUMENT} among the app's arguments asks for it. */
    static void fromArguments(String[] args) {
        if (Arrays.asList(args).contains(ARGUMENT)) System.setProperty(FLAG, "true");
    }

    static boolean asked() { return Boolean.getBoolean(FLAG); }

    /**
     * Serves the page from {@code s} too (its files need no token: the page asks for one), and tells the core's places
     * of each window that goes (a tab closed, a program killed), whichever program hosts the server.
     */
    static void serve(WireServer s) {
        s.page("/", PAGE);
        s.onGone(app.unichat.service.WindowStates.shared()::gone); // a window gone has no page, focus nor notices left
        s.reserve(app.unichat.service.JavaWindowOpener.ID); // the Java window's id: a tab never speaks as it
    }

    /** Opens the page {@code s} serves, with a one-time code where only the page reads it. */
    static void open(WireServer s, Consumer<String> browser) {
        System.out.println("The web window is at " + s.address()); // not its code
        browser.accept(s.address() + "#" + s.oneTimeCode(CODE_VALID));
    }

    /**
     * Opens a new page, with a new code, each time Unichat is opened again on this folder ({@code claim}'s show
     * requests): the way back in for a tab that lost its code (a browser restarted, a tab duplicated, the address typed).
     */
    static void openEachTimeAsked(OneInstance claim, WireServer s, Consumer<String> browser) {
        claim.onShow(() -> open(s, browser));
    }

    /** Serves {@code roles} and the page, and opens it, when asked for; null otherwise or when it can't start. */
    static @Nullable WireServer openIfAsked(Map<String, WireServer.Role> roles, Consumer<String> browser) {
        if (!asked()) return null;
        try {
            WireServer s = WireServer.start(roles);
            serve(s);
            open(s, browser);
            return s;
        } catch (IOException e) {
            System.err.println("The web window couldn't start: " + e.getMessage());
            return null;
        }
    }
}
