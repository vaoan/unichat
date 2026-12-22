package app.unichat;

import app.unichat.service.ChatService;
import app.unichat.wire.CoreRoles;
import app.unichat.wire.WireServer;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.Arrays;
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

    /** Serves the session's roles and the page, and opens it, when asked for; null otherwise or when it can't start. */
    static @Nullable WireServer openIfAsked(ChatService svc, Consumer<String> browser) {
        if (!Boolean.getBoolean(FLAG)) return null;
        try {
            WireServer s = WireServer.start(CoreRoles.window(svc, null));
            s.page("/", PAGE);
            System.out.println("The web window is at " + s.address()); // not its token
            browser.accept(s.address() + "#" + s.oneTimeCode(CODE_VALID));
            return s;
        } catch (IOException e) {
            System.err.println("The web window couldn't start: " + e.getMessage());
            return null;
        }
    }
}
