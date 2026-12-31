package app.unichat.ui;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.win32.StdCallLibrary;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.InvocationInterceptor;
import org.junit.jupiter.api.extension.ReflectiveInvocationContext;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * On Windows, the UI thread of the headless platform gets what Windows' own platform gives it (registered for all,
 * `META-INF/services`): OLE, initialized on it. Glass's Windows platform calls {@code OleInitialize} on its thread; the
 * headless one doesn't, and GStreamer's player (JavaFX's media) crashes the JVM when it's disposed on a thread without it.
 * Done once, as soon as a test's setup has started JavaFX, before the test or its clean-up disposes a player.
 */
public final class WindowsFxThread implements InvocationInterceptor {
    static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    private static final AtomicBoolean DONE = new AtomicBoolean();

    @Override
    public void interceptBeforeAllMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> m, ExtensionContext c) throws Throwable {
        invocation.proceed();
        ole();
    }

    @Override
    public void interceptBeforeEachMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> m, ExtensionContext c) throws Throwable {
        invocation.proceed();
        ole();
    }

    @Override
    public void interceptAfterEachMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> m, ExtensionContext c) throws Throwable {
        ole(); // the test may have started JavaFX itself; its clean-up disposes players
        invocation.proceed();
    }

    @Override
    public void interceptAfterAllMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> m, ExtensionContext c) throws Throwable {
        ole();
        invocation.proceed();
    }

    @Override
    public void interceptTestMethod(Invocation<Void> invocation, ReflectiveInvocationContext<Method> m, ExtensionContext c) throws Throwable {
        ole();
        invocation.proceed();
    }

    /** OLE on the UI thread, once it's there; nothing off Windows, or before JavaFX started. */
    static void ole() throws InterruptedException {
        if (!WINDOWS || DONE.get()) return;
        Integer result;
        try {
            result = LeftoverWindows.onFx(() -> Ole32.LIB.OleInitialize(Pointer.NULL));
        } catch (java.util.concurrent.ExecutionException e) {
            throw new IllegalStateException("OleInitialize on the UI thread threw", e.getCause());
        }
        if (result == null) return; // no UI thread yet: the next step tries again
        DONE.set(true);
        // S_OK, or S_FALSE when it was already initialized on that thread: anything else is a failure to say.
        if (result != 0 && result != 1) throw new IllegalStateException("OleInitialize on the UI thread failed: 0x" + Integer.toHexString(result));
    }

    /** Whether the UI thread has OLE: for the test that checks this does its job. */
    static boolean done() {
        return DONE.get();
    }

    @SuppressWarnings({"PMD.MethodNamingConventions", "checkstyle:MethodName"}) // JNA binds each by its Win32 name
    interface Ole32 extends StdCallLibrary {
        Ole32 LIB = Native.load("ole32", Ole32.class);

        int OleInitialize(Pointer reserved);

        void OleUninitialize();
    }
}
