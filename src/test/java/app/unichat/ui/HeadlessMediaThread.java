package app.unichat.ui;

import app.unichat.support.Os;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.win32.StdCallLibrary;
import javafx.application.Platform;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Before the first test class of a headless UI run on Windows (registered for all, `META-INF/services`): JavaFX is
 * started and its FX thread joins COM with {@code OleInitialize}, as Glass Windows does on its own toolkit thread. The
 * headless platform doesn't, and JavaFX's Windows player, made on the FX thread, then never got ready: on the person's
 * PC a test waited three minutes for READY (2026-12-31). Elsewhere, or with a real window system, nothing is done.
 */
public final class HeadlessMediaThread implements BeforeAllCallback { // NOPMD: TestClassWithoutTestCases, a helper for tests, not one
    private static final AtomicBoolean DONE = new AtomicBoolean();
    /** OleInitialize's "already initialized on this thread": fine. */
    private static final int S_FALSE = 1;

    @Override
    public void beforeAll(ExtensionContext context) throws Exception {
        if (!needed(Os.windows(), System.getProperty("glass.platform"), System.getProperty("unichat.uiTests"))) return;
        if (!DONE.compareAndSet(false, true)) return;
        CompletableFuture<Void> up = new CompletableFuture<>();
        try {
            Platform.startup(() -> up.complete(null));
        } catch (IllegalStateException running) {
            up.complete(null);
        }
        up.get();
        Platform.setImplicitExit(false);
        int result = FxWait.fx(() -> Ole32.LIB.OleInitialize(null));
        check(result);
    }

    /** Whether this run needs it: Windows, JavaFX's headless platform, UI tests. */
    static boolean needed(boolean windows, @Nullable String glassPlatform, @Nullable String uiTests) {
        return windows && "Headless".equals(glassPlatform) && "true".equals(uiTests);
    }

    /** {@code result} of OleInitialize: S_OK or S_FALSE, or the FX thread can't play media and every media test would wait. */
    static void check(int result) {
        if (result != 0 && result != S_FALSE) {
            throw new IllegalStateException("OleInitialize on the FX thread failed: 0x" + Integer.toHexString(result));
        }
    }

    /** The one call of ole32.dll's this needs; loaded only on Windows, when it's needed. */
    @SuppressWarnings({"PMD.MethodNamingConventions", "checkstyle:MethodName"}) // JNA binds it by its Win32 name
    interface Ole32 extends StdCallLibrary {
        Ole32 LIB = Native.load("ole32", Ole32.class);

        int OleInitialize(@Nullable Pointer reserved);
    }
}
