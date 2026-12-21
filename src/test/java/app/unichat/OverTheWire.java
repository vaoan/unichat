package app.unichat;

import app.unichat.service.ChatService;
import app.unichat.service.Saving;
import app.unichat.service.Savings;
import app.unichat.service.WindowSide;
import app.unichat.wire.CoreRoles;
import app.unichat.wire.RemoteCore;
import app.unichat.wire.WireClient;
import app.unichat.wire.WireServer;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * With {@code -Pover-the-wire} ({@code unichat.overTheWire}): the window a test builds speaks to the core through the
 * protocol, as one in another process would. The service it's given is served on the loopback address
 * ({@link CoreRoles#full}) and the window holds a {@link WireClient}'s proxy of it, and of each of the core's roles.
 * Without the flag it does nothing.
 */
public final class OverTheWire implements BeforeEachCallback, AfterEachCallback {
    static final String FLAG = "unichat.overTheWire";

    /** A service served to a window, and the window's proxy of it. */
    private record Held(ChatService real, ChatService remote, WireServer server, WireClient client) {}

    private static final List<Held> HELD = new CopyOnWriteArrayList<>();

    @Override
    public void beforeEach(ExtensionContext context) {
        if (Boolean.getBoolean(FLAG)) on();
    }

    /** From here to the test's end, the windows it builds speak to the core through the protocol, flag or not. */
    public static void on() {
        WindowSide.use(OverTheWire::through);
    }

    @Override
    public void afterEach(ExtensionContext context) {
        WindowSide.use(UnaryOperator.identity());
        for (Held h : HELD) {
            h.client().close();
            h.server().close();
        }
        HELD.clear();
    }

    private static synchronized ChatService through(ChatService svc) {
        if (Proxy.isProxyClass(svc.getClass())) return svc; // already the window's
        for (Held h : HELD) if (h.real() == svc) return h.remote();
        try {
            WireServer server = WireServer.start(CoreRoles.full(svc)); // NOPMD: CloseResource, held in HELD and closed after each test
            WireClient client = WireClient.connect(server.address(), server.token()); // NOPMD: CloseResource, held in HELD and closed after each test
            RemoteCore core = RemoteCore.use(client);
            Function<ChatService, Saving> before = Savings.current();
            Savings.use(s -> s == core.chat() ? core.saving() : before.apply(s));
            HELD.add(new Held(svc, core.chat(), server, client));
            return core.chat();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
