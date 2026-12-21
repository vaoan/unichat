package app.unichat.service;

import java.util.function.UnaryOperator;

/**
 * How a window holds the session's service it was given: as it is (one program), or through the protocol to the core
 * ({@code app.unichat.wire}: the tests' over-the-wire run). The window's roots ({@code MainView}, the settings window)
 * take theirs through here, so every part of the window below them speaks to the core as another process would.
 */
public final class WindowSide {
    private static volatile UnaryOperator<ChatService> through = UnaryOperator.identity();

    private WindowSide() {}

    /** The service as the window holds it. Given one it already holds, the same one. */
    public static ChatService of(ChatService svc) { return through.apply(svc); }

    public static void use(UnaryOperator<ChatService> f) { through = f; }
}
