package app.unichat;

import app.unichat.service.ChatService;
import app.unichat.service.WindowSide;
import app.unichat.wire.CoreRoles;
import app.unichat.wire.RemoteCore;
import app.unichat.wire.WireClient;
import app.unichat.wire.WireServer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * With {@code -Pover-the-wire} ({@code unichat.overTheWire}): the window a test builds speaks to the core through the
 * protocol, as one in another process would. The service it's given is served on the loopback address
 * ({@link CoreRoles#full}) and the window holds a {@link WireClient}'s proxy of it, and of each of the core's roles;
 * each window's own roles ({@code WindowSide.roles}) come through a link named after that window.
 * Without the flag it does nothing. With {@code -Dunichat.rustCore=<binary>} too, the windows speak to the Rust core
 * ({@link RustCore}) in front of that Java core, as a port of it is proved.
 */
public final class OverTheWire implements BeforeEachCallback, AfterEachCallback {
    static final String FLAG = "unichat.overTheWire";

    /** A service served to a window, and the window's proxy of it. */
    private record Held(ChatService real, ChatService remote, WireServer server, RemoteCore core, @Nullable RustCore rust) {
        /** Where windows speak to this core: the Rust core in front of it when the suite runs through one. */
        URI address() {
            return rust == null ? server.address() : rust.address();
        }

        /** Ends the window's link, the Rust core in front (if any) and the Java core's server, in that order. */
        void close() {
            core.close();
            try {
                if (rust != null) rust.close(); // fails the test when a method it ports reached the Java core
            } finally {
                server.close();
            }
        }
    }

    private static final List<Held> HELD = new CopyOnWriteArrayList<>();
    /** Each window's own link to the core, named after it, as a window in another process speaks for itself. */
    private static final List<WireClient> WINDOWS = new CopyOnWriteArrayList<>();

    @Override
    public void beforeEach(ExtensionContext context) {
        if (Boolean.getBoolean(FLAG)) on();
    }

    /** From here to the test's end, the windows it builds speak to the core through the protocol, flag or not. */
    public static void on() {
        WindowSide.use(OverTheWire::through, OverTheWire::roles);
    }

    @Override
    public void afterEach(ExtensionContext context) {
        WindowSide.inProcess();
        WINDOWS.forEach(WireClient::close);
        WINDOWS.clear();
        @Nullable AssertionError failed = null;
        for (Held h : HELD) {
            try {
                h.close();
            } catch (AssertionError e) { // the others still end, and the test fails after
                failed = e;
            }
            // The window's files went to the core's queue, which outlives a window: the test's ends with it, and none
            // is tried again after it.
            app.unichat.service.UploadQueue.forget(h.real());
        }
        HELD.clear();
        if (failed != null) throw failed;
    }

    /** Window {@code window}'s roles in the core serving {@code svc}, through a link of its own named after it. */
    private static synchronized app.unichat.api.WindowRoles roles(ChatService svc, String window) {
        ChatService remote = through(svc);
        for (Held h : HELD) {
            if (h.remote() != remote) continue;
            try {
                WireClient client = WireClient.connect(h.address(), h.server().token(), window);
                WINDOWS.add(client);
                return RemoteCore.windowRoles(client);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        throw new IllegalStateException("no core serves " + svc);
    }

    private static synchronized ChatService through(ChatService svc) {
        if (Proxy.isProxyClass(svc.getClass())) return svc; // already the window's
        for (Held h : HELD) if (h.real() == svc) return h.remote();
        try {
            WireServer server = WireServer.start(CoreRoles.full(svc)); // NOPMD: CloseResource, held in HELD and closed after each test
            @Nullable String binary = RustCore.binary();
            RustCore rust = binary == null ? null : RustCore.start(binary, server.address()); // NOPMD: CloseResource, held in HELD and closed after each test
            URI address = rust == null ? server.address() : rust.address();
            WireClient client = WireClient.connect(address, server.token()); // NOPMD: CloseResource, its core is held in HELD and closed after each test
            RemoteCore core = RemoteCore.use(client); // NOPMD: CloseResource, held in HELD and closed after each test
            HELD.add(new Held(svc, core.chat(), server, core, rust));
            return core.chat();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
