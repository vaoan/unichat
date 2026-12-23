package app.unichat.service;

import app.unichat.api.WindowRoles;

import java.util.function.BiFunction;
import java.util.function.UnaryOperator;

/**
 * How a window holds the session's service it was given, and its own roles: as they are (one program), or through the
 * protocol to the core ({@code app.unichat.wire}: the tests' over-the-wire run). The window's roots ({@code MainView},
 * the settings window) take theirs through here, so every part of the window below them speaks to the core as another
 * process would.
 */
public final class WindowSide {
    private static volatile UnaryOperator<ChatService> through = UnaryOperator.identity();
    private static volatile BiFunction<ChatService, String, WindowRoles> roles = WindowSide::own;

    private WindowSide() {}

    /** The service as the window holds it. Given one it already holds, the same one. */
    public static ChatService of(ChatService svc) { return through.apply(svc); }

    /** Window {@code window}'s roles for the session {@code svc}, as the window holds them. */
    public static WindowRoles roles(ChatService svc, String window) { return roles.apply(svc, window); }

    /** The window holds the service through {@code service} and its roles through {@code windowRoles} from now. */
    public static void use(UnaryOperator<ChatService> service, BiFunction<ChatService, String, WindowRoles> windowRoles) {
        through = service;
        roles = windowRoles;
    }

    /** As one program holds them: the service and the core's own roles. */
    public static void inProcess() {
        use(UnaryOperator.identity(), WindowSide::own);
    }

    private static WindowRoles own(ChatService svc, String window) { return WindowViews.of(svc).roles(window); }
}
