package app.unichat;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import org.jspecify.annotations.Nullable;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryNotificationInfo;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.management.NotificationEmitter;

/**
 * Starting again by itself when Unichat can't go on: an OutOfMemoryError in any thread (it once killed the sync, so no
 * message arrived, and froze the window), the heap still nearly full right after a collection (the step before that
 * error), or a window that stopped answering ({@link FxWatch}). What happened goes to the log with every thread's
 * stack; then the same program is started again, which waits for this one to end, and this one exits. At most
 * {@link #MAX_IN_A_ROW} times in a row, so a problem at start can't loop.
 */
final class Recovery {
    static final int MAX_IN_A_ROW = 3;
    /** Running this long counts as healthy: the count of restarts in a row starts over. */
    static final Duration HEALTHY = Duration.ofMinutes(10);
    /** Share of the old generation still in use after a collection that means the heap is about to run out. */
    static final double NEARLY_FULL = 0.95;
    private static final String MARK = "--unichat-after=";
    /** Said to a core started again while its window was open: that window ended with the core before, so it opens one. */
    static final String REOPEN = "--reopen-window";
    /**
     * When an exit that hangs is cut short. The shutdown hook stops the local server meanwhile (its bridges, then tuwunel
     * with its grace: {@code LocalServer.LONGEST_STOP}); 20 s cut tuwunel off mid-write.
     */
    static final Duration HALT_AFTER = Duration.ofSeconds(60);

    private static final AtomicBoolean RESTARTING = new AtomicBoolean();
    private static volatile int restartsSoFar;
    private static volatile boolean installed;
    /** What this program is to its pair ({@code --core}, {@code --window}), kept when it starts again; null for one program. */
    private static volatile @Nullable String asRole;
    /** Whether a window of this program's is open right now, asked when it starts again (the core's: its Java window). */
    private static volatile java.util.function.BooleanSupplier windowOpen = () -> false;

    private Recovery() { }

    /** How this run was started: after which process ({@code -1}: none), the restarts in a row, and the app's arguments. */
    @SuppressWarnings("ArrayRecordComponent") // the arguments as main gets them, never compared
    record Start(long waitFor, int restarts, String[] args) {
        static Start of(String[] args) {
            long after = -1;
            int restarts = 0;
            List<String> rest = new ArrayList<>();
            for (String a : args) {
                if (a.startsWith(MARK)) {
                    // Written by the run before; one that doesn't read as "<pid>:<count>" is taken as no mark at all.
                    String[] v = a.substring(MARK.length()).split(":");
                    Long pid = v.length == 2 ? app.unichat.support.Numbers.longOf(v[0]) : null;
                    Integer count = v.length == 2 ? app.unichat.support.Numbers.intOf(v[1]) : null;
                    if (pid != null && count != null) {
                        after = pid;
                        restarts = count;
                    }
                } else {
                    rest.add(a);
                }
            }
            return new Start(after, restarts, rest.toArray(String[]::new));
        }

        /** Whether this run was started again while its window was open, and opens one. */
        boolean reopensWindow() { return java.util.Arrays.asList(args).contains(REOPEN); }

        /** Waits for the run that started this one to end: two never share the data folder or the server's ports. */
        void waitForThePrevious() {
            if (waitFor >= 0) ProcessHandle.of(waitFor).ifPresent(p -> p.onExit().join());
        }
    }

    /**
     * From now on, an error that leaves Unichat unable to go on starts it again, as {@code role} ({@code --core},
     * {@code --window}; null for one program).
     */
    static void install(Start start, @Nullable String role) {
        asRole = role;
        restartsSoFar = start.restarts();
        installed = true;
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> uncaught(t, e, Recovery::restart));
        watchMemory();
    }

    /** Asked when starting again: whether this program's window is open (the core's Java window), so the next opens one. */
    static void windowOpenWhen(java.util.function.BooleanSupplier open) { windowOpen = open; }

    /** What a thread's error does: said, and a start again when it's fatal. */
    @SuppressFBWarnings(value = "INFORMATION_EXPOSURE_THROUGH_AN_ERROR_MESSAGE", justification = "the trace goes to stderr, which is the person's own log (AppLog, through Redactor), never to anyone else")
    static void uncaught(Thread t, Throwable e, java.util.function.Consumer<String> restart) {
        try {
            System.err.println("Uncaught in " + t.getName() + ": " + e);
            e.printStackTrace(System.err); // the log (AppLog): what printStackTrace() wrote to as well
        } catch (Throwable unsaid) {
            // Out of memory, saying it can run out too: the restart mustn't depend on it.
        }
        if (fatal(e)) restart.accept("a thread ran out of memory (" + t.getName() + ")");
    }

    /** Watches the UI thread too, once it exists; nothing when recovery isn't on (tests, snapshot runs). */
    static void watchUi() {
        if (installed) FxWatch.start(() -> restart("the window stopped answering for a minute"));
    }

    /** Errors after which nothing in the program can be trusted to work. */
    static boolean fatal(Throwable e) {
        return e instanceof VirtualMachineError;
    }

    static boolean mayRestart(int restarts, Duration uptime) {
        return nextCount(restarts, uptime) <= MAX_IN_A_ROW;
    }

    /** The restarts in a row the next run carries. */
    static int nextCount(int restarts, Duration uptime) {
        return uptime.compareTo(HEALTHY) >= 0 ? 1 : restarts + 1;
    }

    /**
     * The command that starts this program again: as it was started, without the previous mark, plus the new one; with
     * {@code role} ({@code --core}, {@code --window}; null for one program) when the system's command line lacks it.
     */
    static List<String> command(String program, List<String> args, @Nullable String role, long pid, int restarts) {
        return command(program, args, role, false, pid, restarts);
    }

    /** As above; {@code reopen}: its window was open, so the next run opens one (said again only while it is). */
    static List<String> command(String program, List<String> args, @Nullable String role, boolean reopen, long pid, int restarts) {
        List<String> c = new ArrayList<>();
        c.add(program);
        for (String a : args) if (!a.startsWith(MARK) && !REOPEN.equals(a)) c.add(a);
        if (role != null && !args.contains(role)) c.add(role); // a plain start that went on as a window has it in memory only
        if (reopen) c.add(REOPEN);
        c.add(MARK + pid + ":" + restarts);
        return c;
    }

    /**
     * What takes this program's windows away before it ends (the window's program sets it); nothing by default. While the
     * JVM ends, JavaFX's own shutdown hook takes the drawing away, and a window still up took clicks it could no longer
     * draw ("GraphicsPipeline.getPipeline() is null" at every mouse move, for up to {@link #HALT_AFTER}).
     */
    private static volatile Runnable beforeEnding = () -> { };

    static void beforeEnding(Runnable hideWindows) { beforeEnding = hideWindows; }

    /** Logs why with every thread's stack, then {@link #steps}: once. */
    static void restart(String why) {
        restart(why, Recovery::startNext, Recovery::end);
    }

    /** {@link #restart(String)} with how the next run starts (told whether its window reopens) and how this one ends. */
    static void restart(String why, java.util.function.Consumer<Boolean> startNext, Runnable end) {
        if (!RESTARTING.compareAndSet(false, true)) return;
        try {
            System.err.println("Recovery: " + why + "; starting again.");
            System.err.println(threads());
        } catch (Throwable unsaid) {
            // out of memory to say it: starting again matters more
        }
        boolean reopen = windowOpen.getAsBoolean(); // asked before the windows go
        steps(why, () -> startNext.accept(reopen), end);
    }

    /** The windows go, then the next run starts when allowed, then this one ends; a failure hiding them stops neither. */
    static void steps(String why, Runnable startNext, Runnable end) {
        try {
            beforeEnding.run();
        } catch (Throwable e) {
            System.err.println("Recovery: the windows didn't go before starting again (" + why + "): " + e);
        }
        startNext.run();
        end.run();
    }

    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "starts this same program again: its own command and arguments from ProcessHandle.info() plus two of ours, as a list, no shell")
    private static void startNext(boolean reopen) {
        Duration uptime = Duration.ofMillis(ManagementFactory.getRuntimeMXBean().getUptime());
        List<String> self = app.unichat.support.SelfCommand.current();
        if (mayRestart(restartsSoFar, uptime) && !self.isEmpty()) {
            try {
                new ProcessBuilder(command(self.getFirst(), self.subList(1, self.size()), asRole, reopen, ProcessHandle.current().pid(),
                        nextCount(restartsSoFar, uptime))).inheritIO().start();
            } catch (Exception e) {
                System.err.println("Recovery: could not start again: " + e);
            }
        } else {
            System.err.println("Recovery: " + MAX_IN_A_ROW + " restarts in a row, not starting again.");
        }
    }

    /** Ending can hang where things are broken: a shutdown hook flushes what was chosen, then it's cut short. */
    @SuppressFBWarnings(value = "DM_EXIT", justification = "starting over means this JVM ends (as its NOPMD says)")
    private static void end() {
        Thread end = new Thread(() -> System.exit(3), "recovery-exit"); // NOPMD: DoNotTerminateVM, starting over means this JVM ends
        end.setDaemon(true);
        end.start();
        Thread halt = new Thread(() -> {
            try {
                end.join(HALT_AFTER.toMillis());
            } catch (InterruptedException ignored) {
                // halting anyway
            }
            Runtime.getRuntime().halt(3); // NOPMD: DoNotTerminateVM, when exit itself hangs
        }, "recovery-halt");
        halt.start();
    }

    /** How many classes the log names when memory is full. */
    static final int HEAVIEST_SHOWN = 25;

    /**
     * What fills the memory: the {@code count} classes taking most of it (the JVM's class histogram, as
     * {@code jcmd GC.class_histogram} gives it). A restart for memory said only that it was full, and a probe of the
     * sticker panel with real stickers couldn't find what had filled it.
     */
    static String heaviest(int count) {
        try {
            Object out = ManagementFactory.getPlatformMBeanServer().invoke(
                    new javax.management.ObjectName("com.sun.management:type=DiagnosticCommand"), "gcClassHistogram",
                    new Object[] {new String[0]}, new String[] {String[].class.getName()});
            return readable(String.valueOf(out), count);
        } catch (Exception e) {
            return "Memory: no class histogram (" + e + ")";
        }
    }

    private static final java.util.regex.Pattern HISTOGRAM_ROW =
            java.util.regex.Pattern.compile("^\\s*(\\d+):\\s+(\\d+)\\s+(\\d+)\\s+(.+?)\\s*$");
    private static final java.util.regex.Pattern HISTOGRAM_TOTAL =
            java.util.regex.Pattern.compile("^\\s*Total\\s+(\\d+)\\s+(\\d+)\\s*$");

    /**
     * The histogram as the log can keep it: the {@code Redactor} turns any run of 7+ digits into {@code <number>},
     * and a histogram is nothing else, so counts and sizes are written in units ({@code 38.6 MB, 298k objects}).
     */
    static String readable(String histogram, int count) {
        StringBuilder out = new StringBuilder("Memory: what fills it (classes by size)");
        int shown = 0;
        for (String line : histogram.split("\n")) {
            java.util.regex.Matcher total = HISTOGRAM_TOTAL.matcher(line);
            Long totalBytes = total.matches() ? app.unichat.support.Numbers.longOf(total.group(2)) : null;
            Long totalObjects = total.matches() ? app.unichat.support.Numbers.longOf(total.group(1)) : null;
            String row = heaviestRow(line);
            if (totalBytes != null && totalObjects != null) {
                out.append("\nTotal: ").append(size(totalBytes)).append(", ").append(objects(totalObjects));
            } else if (shown < count && row != null) {
                out.append('\n').append(row);
                shown++;
            }
        }
        return out.toString();
    }

    /** One histogram row ({@code 1:  298123  38600000  [B (java.base@25)}) in units, or null when it isn't a row. */
    static @Nullable String heaviestRow(String line) {
        java.util.regex.Matcher m = HISTOGRAM_ROW.matcher(line);
        if (!m.matches()) return null;
        Long instances = app.unichat.support.Numbers.longOf(m.group(2));
        Long bytes = app.unichat.support.Numbers.longOf(m.group(3));
        if (instances == null || bytes == null) return null; // past a long: not a row we can read
        String name = m.group(4).replaceAll("@[^)\\s]*\\)", ")");
        return "  " + m.group(1) + ". " + name + " - " + size(bytes) + ", " + objects(instances);
    }

    private static String size(long bytes) {
        double b = bytes;
        if (b >= 1024 * 1024) return String.format(Locale.ROOT, "%.1f MB", b / (1024 * 1024));
        if (b >= 1024) return String.format(Locale.ROOT, "%.1f KB", b / 1024);
        return String.format(Locale.ROOT, "%.0f B", b);
    }

    private static String objects(long instances) {
        double n = instances;
        if (n < 1000) return String.format(Locale.ROOT, "%.0f objects", n);
        if (n < 1_000_000) return String.format(Locale.ROOT, "%.0fk objects", n / 1000);
        return String.format(Locale.ROOT, "%.1fM objects", n / 1_000_000);
    }

    /** Restarts when the heap is still {@link #NEARLY_FULL} right after a collection: the step before running out. */
    private static void watchMemory() {
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            long max = pool.getUsage().getMax();
            if (pool.getType() != MemoryType.HEAP || !pool.isCollectionUsageThresholdSupported() || max <= 0) continue;
            if (!pool.getName().toLowerCase(Locale.ROOT).contains("old")) continue;
            pool.setCollectionUsageThreshold((long) (max * NEARLY_FULL));
        }
        ((NotificationEmitter) ManagementFactory.getMemoryMXBean()).addNotificationListener((n, h) -> {
            if (!MemoryNotificationInfo.MEMORY_COLLECTION_THRESHOLD_EXCEEDED.equals(n.getType()) || !CHECKING.compareAndSet(false, true)) return;
            try {
                MemoryPoolMXBean old = oldGeneration();
                if (old != null && reallyFull(System::gc, () -> old.getUsage().getUsed(), old.getCollectionUsageThreshold())) {
                    System.err.println(heaviest(HEAVIEST_SHOWN));
                    restart("memory still nearly full after a full collection");
                } else {
                    System.err.println("Memory: the old generation was mostly garbage; collected, not restarting.");
                }
            } finally {
                CHECKING.set(false);
            }
        }, null, null);
    }

    /** One check at a time: a full collection can bring more notifications while it runs. */
    private static final AtomicBoolean CHECKING = new AtomicBoolean();

    /**
     * Whether the heap is really nearly full: G1 measures the old generation after young collections too, which leave
     * its garbage (only a mixed or full cycle sweeps it), so the threshold alone took garbage for use and restarted
     * Unichat for nothing. A full collection ({@code collectAll}, a short pause, only when the threshold is crossed) decides.
     */
    static boolean reallyFull(Runnable collectAll, java.util.function.LongSupplier usedAfter, long limit) {
        collectAll.run();
        return usedAfter.getAsLong() >= limit;
    }

    private static @Nullable MemoryPoolMXBean oldGeneration() {
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP && pool.isCollectionUsageThresholdSupported()
                    && pool.getName().toLowerCase(Locale.ROOT).contains("old") && pool.getCollectionUsageThreshold() > 0) {
                return pool;
            }
        }
        return null;
    }

    private static String threads() {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<Thread, StackTraceElement[]> e : Thread.getAllStackTraces().entrySet()) {
            out.append('"').append(e.getKey().getName()).append("\" ").append(e.getKey().getState()).append('\n');
            for (StackTraceElement s : e.getValue()) out.append("\tat ").append(s).append('\n');
        }
        return out.toString();
    }
}
