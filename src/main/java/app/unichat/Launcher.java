package app.unichat;

/**
 * Plain main class for the fat jar / jpackage: JavaFX refuses to start from a main class that
 * extends Application when javafx modules are on the classpath instead of the module path.
 */
public final class Launcher {
    private Launcher() {}

    public static void main(String[] args) {
        app.unichat.cloud.PasskeyProbe.fromArguments(args); // the installed app takes arguments, not -D
        WebFront.fromArguments(args);
        CoreWindow.fromArguments(args); // a window alone: its own folder from here on, the core's kept
        if (CoreMain.asked(args)) {
            runCore();
            return;
        }
        if (CoreWindow.coreDir() == null && System.getProperty("unichat.snapshot") == null
                && CoreWindow.coreRuns(app.unichat.support.DataDir.of())) {
            // A core alone runs this folder's session: a second session here would fight it for the same files and ports.
            System.err.println("A Unichat core runs for this data folder: open its window with " + CoreWindow.ARGUMENT + ".");
            return;
        }
        Recovery.Start start = Recovery.Start.of(args);
        start.waitForThePrevious(); // started again by Recovery: the run before must be gone first
        // Tests and snapshot runs keep their output on the console only, and never start again by themselves.
        if (System.getProperty("unichat.snapshot") == null) {
            // Opened again while it runs (Windows, with the first in the tray), or beside a core alone: the first shows
            // its window and this one ends.
            if (secondOn(app.unichat.settings.Settings.dataDir())) return;
            AppLog.install();
            Recovery.install(start);
        }
        UnichatApp.main(start.args());
    }

    /** Whether another Unichat holds {@code dir}: this one ends, and that one was asked to show its window. */
    static boolean secondOn(java.nio.file.Path dir) {
        return !OneInstance.first(dir); // macOS too: a core alone beside the app ran the session twice
    }

    /** The core alone ({@code --core}): one per data folder, its output in the log, said ready on the console. */
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "DM_EXIT", justification = "the core's process ends with its code")
    private static void runCore() {
        java.io.PrintStream console = System.out; // NOPMD: CloseResource, the console, before the log takes System.out
        if (!OneInstance.first(app.unichat.settings.Settings.dataDir())) {
            console.println("Unichat already runs for this data folder.");
            System.exit(1); // NOPMD: DoNotTerminateVM, the core's process ends with its code
        }
        AppLog.install();
        int code;
        try {
            code = CoreMain.run(console);
        } catch (Exception e) {
            console.println("The core couldn't start: " + e);
            code = 1;
        }
        System.exit(code); // NOPMD: DoNotTerminateVM, the core's process ends with its code
    }
}
