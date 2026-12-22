package app.unichat;

import app.unichat.service.ChatService;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import org.jspecify.annotations.Nullable;

/** A core alone, as {@code --core} runs it, for tests in other packages: with a session saved, or none yet. */
public final class CoreAlone implements AutoCloseable {
    private final CoreMain.Running core;

    private CoreAlone(CoreMain.Running core) {
        this.core = core;
    }

    /** Serving {@code restored} at once, or waiting for a sign-in when null. */
    public static CoreAlone start(@Nullable ChatService restored) throws IOException {
        return new CoreAlone(new CoreMain.Running(restored));
    }

    /** The same, its whole Unichat's end ("Salir" in a window) running {@code quit}. */
    public static CoreAlone start(@Nullable ChatService restored, Runnable quit) throws IOException {
        return new CoreAlone(new CoreMain.Running(restored, new CoreMain.Side(app.unichat.api.SystemNotices.NONE,
                s -> new app.unichat.service.Session.Shown() { }, quit), () -> () -> true));
    }

    /** A window of the core's, named {@code window}, over the wire as a window alone speaks to it. */
    public app.unichat.wire.WireClient connect(String window) throws IOException {
        return app.unichat.wire.WireClient.connect(address(), core.server().token(), window);
    }

    public URI address() { return core.server().address(); }

    /** A code for the web window's address, traded once for the token. */
    public String oneTimeCode() { return core.server().oneTimeCode(Duration.ofMinutes(1)); }

    @Override
    public void close() {
        core.close();
    }
}
