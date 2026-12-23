package app.unichat;

/**
 * Plain main class for the fat jar / jpackage: JavaFX refuses to start from a main class that
 * extends Application when javafx modules are on the classpath instead of the module path.
 */
public final class Launcher {
    private Launcher() {}

    public static void main(String[] given) {
        // Started again by Recovery: the run before must be gone first, before this start asks anything of the folder
        // (a plain start would find the dying one and only ask it to show).
        Recovery.Start start = afterThePrevious(given, Recovery.Start::waitForThePrevious);
        String[] args = start.args();
        app.unichat.cloud.PasskeyProbe.fromArguments(args); // the installed app takes arguments, not -D
        WebFront.fromArguments(args);
        if (CoreStart.wanted(args, System.getProperty("unichat.snapshot") != null, Boolean.getBoolean("unichat.oneProgram"),
                WebFront.asked())) {
            // The plain start: the core is a program of its own, and this one is only its window.
            switch (CoreStart.on(app.unichat.support.DataDir.of()).run()) {
                case SHOWN -> { return; } // the core there opens its window
                case FAILED -> exit(1);
                case WINDOW -> args = withWindow(args);
            }
        }
        CoreWindow.fromArguments(args); // a window alone: its own folder from here on, the core's kept
        if (CoreMain.asked(args)) {
            runCore(start);
            return;
        }
        if (CoreWindow.coreDir() == null && System.getProperty("unichat.snapshot") == null
                && CoreWindow.coreRuns(app.unichat.support.DataDir.of())) {
            // A core alone runs this folder's session: a second session here would fight it for the same files and ports.
            System.err.println("A Unichat core runs for this data folder: open its window with " + CoreWindow.ARGUMENT + ".");
            return;
        }
        // Tests and snapshot runs keep their output on the console only, and never start again by themselves.
        if (System.getProperty("unichat.snapshot") == null) {
            // Opened again while it runs (Windows, with the first in the tray), or beside a core alone: the first shows
            // its window and this one ends.
            if (secondOn(app.unichat.settings.Settings.dataDir())) return;
            AppLog.install();
            Recovery.install(start, CoreWindow.coreDir() != null ? CoreWindow.ARGUMENT : null); // a window starts again as one
        }
        UnichatApp.main(args);
    }

    /** This start's mark read, and the run that left it ({@code waitFor}) gone before anything else. */
    static Recovery.Start afterThePrevious(String[] given, java.util.function.Consumer<Recovery.Start> waitFor) {
        Recovery.Start start = Recovery.Start.of(given);
        waitFor.accept(start);
        return start;
    }

    /** {@code args} with {@link CoreWindow#ARGUMENT}: this start goes on as the core's window. */
    static String[] withWindow(String[] args) {
        String[] w = java.util.Arrays.copyOf(args, args.length + 1);
        w[args.length] = CoreWindow.ARGUMENT;
        return w;
    }

    private static void exit(int code) {
        System.exit(code); // NOPMD: DoNotTerminateVM, the launcher ends with its code when no core came up
    }

    /** Whether another Unichat holds {@code dir}: this one ends, and that one was asked to show its window. */
    static boolean secondOn(java.nio.file.Path dir) {
        return !OneInstance.first(dir); // macOS too: a core alone beside the app ran the session twice
    }

    /** The core alone ({@code --core}): one per data folder, its output in the log, said ready on the console. */
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "DM_EXIT", justification = "the core's process ends with its code")
    private static void runCore(Recovery.Start start) {
        // macOS: the core is no app of its own on screen (no Dock icon, no app menu): only its tray, through AWT.
        System.setProperty("apple.awt.UIElement", "true");
        java.io.PrintStream console = System.out; // NOPMD: CloseResource, the console, before the log takes System.out
        System.exit(core(start, console, CoreSteps.REAL)); // NOPMD: DoNotTerminateVM, the core's process ends with its code
    }

    /** What the core's start does, in order: the real steps, or a test's. */
    interface CoreSteps {
        /** Whether this run holds the data folder (another holding it was asked to show its window). */
        boolean first();

        /** Output to the log from here on. */
        void log();

        /** Started again by itself when it can't go on, as the core. */
        void recover(Recovery.Start start);

        /** Runs the core until it ends, giving its exit code; {@code openWindow}: it opens its window once it serves. */
        int run(java.io.PrintStream console, boolean openWindow) throws java.io.IOException, InterruptedException;

        CoreSteps REAL = new CoreSteps() {
            @Override public boolean first() { return OneInstance.first(app.unichat.settings.Settings.dataDir()); }
            @Override public void log() { AppLog.install(); }
            @Override public void recover(Recovery.Start start) { Recovery.install(start, CoreMain.ARGUMENT); }
            @Override public int run(java.io.PrintStream console, boolean openWindow) throws java.io.IOException, InterruptedException {
                return CoreMain.run(console, openWindow);
            }
        };
    }

    /**
     * The core's start: it takes the folder, logs, starts again by itself when it can't go on (it holds the sync, which
     * running out of memory once killed for good), then runs; its exit code.
     */
    static int core(Recovery.Start start, java.io.PrintStream console, CoreSteps steps) {
        if (!steps.first()) {
            console.println("Unichat already runs for this data folder.");
            return 1;
        }
        steps.log();
        steps.recover(start);
        try {
            return steps.run(console, start.reopensWindow());
        } catch (java.io.IOException | InterruptedException | RuntimeException e) {
            console.println("The core couldn't start: " + e);
            return 1;
        }
    }
}
