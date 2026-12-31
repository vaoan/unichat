package app.unichat.support;

import java.util.ArrayList;
import java.util.List;

/**
 * Marks a window drawing (a list cell's {@code updateItem}, a row built, a header shown): a window never waits on the
 * core there, since a core slow to answer froze the window for a minute (2026-12-30, three times on Windows: a hover
 * bar, a header's badge and a row's compact setting, each a call over the wire). What a drawing needs comes with the
 * rows and views the core already sent, or is fetched off the UI thread and drawn when it comes. A call to the core
 * made while drawing is kept here ({@link #calledCore}), and the tests that run the window over the wire fail on it.
 */
public final class Drawing {
    private Drawing() {}

    private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);
    /** The calls to the core made while drawing, as {@code role.method} and where from: none, ever (at most {@link #KEPT}). */
    private static final List<String> CALLED = new ArrayList<>();
    /** Which ones the log said already: each once. */
    private static final java.util.Set<String> SAID = new java.util.HashSet<>();
    private static final int KEPT = 100;

    /** Runs {@code draw} as drawing: nothing it does may wait on the core. */
    public static void run(Runnable draw) {
        int[] depth = DEPTH.get();
        depth[0]++;
        try {
            draw.run();
        } finally {
            depth[0]--;
        }
    }

    /** Whether this thread is drawing now. */
    public static boolean now() {
        return DEPTH.get()[0] > 0;
    }

    /** A call to the core ({@code what}: role.method) made while drawing: kept for the tests, said once in the log. */
    public static void calledCore(String what) {
        StackTraceElement[] at = new Throwable().getStackTrace();
        StringBuilder where = new StringBuilder(what);
        int named = 0;
        for (int i = 1; i < at.length && named < 8; i++) {
            String c = at[i].getClassName();
            if (!c.startsWith("app.unichat.ui")) continue;
            where.append(" ← ").append(c.substring(c.lastIndexOf('.') + 1)).append('.').append(at[i].getMethodName());
            named++;
        }
        boolean first;
        synchronized (CALLED) {
            first = SAID.size() < KEPT && SAID.add(what);
            if (CALLED.size() < KEPT) CALLED.add(where.toString());
        }
        if (first) System.err.println("A window asked the core while drawing (it never waits on it there): " + where);
    }

    /** The calls to the core made while drawing since the last look, forgotten now (tests). */
    public static List<String> takeCalls() {
        synchronized (CALLED) {
            List<String> taken = List.copyOf(CALLED);
            CALLED.clear();
            return taken;
        }
    }
}
