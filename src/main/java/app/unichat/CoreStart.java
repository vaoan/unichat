package app.unichat;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Unichat opened the plain way is two programs: the core ({@code --core}), which is the whole Unichat with or without a
 * window, and the Java window ({@code --window}). A core already running for the folder is asked to open its window and
 * this start ends; otherwise the core is started as a program of its own, waited for, and this one goes on as its window.
 */
final class CoreStart {
    /** How long a core has to start: past it, this start says why and ends. */
    static final Duration PATIENCE = Duration.ofSeconds(60);

    /** What the start came to. */
    enum Outcome {
        /** A core ran already: it was asked to open its window, and this start ends. */
        SHOWN,
        /** The core was started and serves: this start goes on as its window. */
        WINDOW,
        /** No core: said, and this start ends with an error. */
        FAILED
    }

    private final BooleanSupplier runs;
    private final BooleanSupplier held;
    private final Runnable askToShow;
    private final Supplier<@Nullable BooleanSupplier> start;
    private final Supplier<Instant> clock;
    private final Runnable pause;
    private final PrintStream err;

    /**
     * {@code runs}: whether a core serves the folder; {@code held}: whether a core holds it (serving, starting or still
     * ending); {@code askToShow}: asks that one to open its window; {@code start}:
     * starts the core's program, giving whether it is still alive (null when it couldn't start); {@code pause}: a short
     * wait between looks, against {@code clock}.
     */
    CoreStart(BooleanSupplier runs, BooleanSupplier held, Runnable askToShow, Supplier<@Nullable BooleanSupplier> start,
              Supplier<Instant> clock, Runnable pause, PrintStream err) {
        this.runs = runs;
        this.held = held;
        this.askToShow = askToShow;
        this.start = start;
        this.clock = clock;
        this.pause = pause;
        this.err = err;
    }

    /** The real start on {@code dir}: its lock and link, this program's own command, the system's clock. */
    static CoreStart on(Path dir) {
        return new CoreStart(() -> CoreWindow.coreRuns(dir), () -> OneInstance.held(dir), () -> Launcher.secondOn(dir), () -> {
            // This start's window takes its folder before its core runs: a tray click meanwhile finds it on its way.
            var _ = OneInstance.first(dir.resolve(CoreWindow.FOLDER));
            return startCore();
        }, Instant::now, CoreStart::pause, System.err);
    }

    /**
     * Whether this start splits in two: not when it is one already ({@code --core}, {@code --window}), nor for a
     * snapshot, a run asked to be one program ({@code -Dunichat.oneProgram=true}: tests, development) or the web page
     * beside the window ({@code --web-front}, which opens it from the one program).
     */
    static boolean wanted(String[] args, boolean snapshot, boolean oneProgram, boolean webFront) {
        List<String> a = Arrays.asList(args);
        return !a.contains(CoreMain.ARGUMENT) && !a.contains(CoreWindow.ARGUMENT) && !snapshot && !oneProgram && !webFront;
    }

    Outcome run() {
        Instant deadline = clock.get().plus(PATIENCE);
        // A core that holds the folder without serving is starting (another start's) or still ending (quit just now).
        while (!runs.getAsBoolean() && held.getAsBoolean()) {
            if (!clock.get().isBefore(deadline)) {
                err.println("Unichat's last core is still ending after " + PATIENCE.toSeconds() + " s: its log says why.");
                return Outcome.FAILED;
            }
            pause.run();
        }
        if (runs.getAsBoolean()) {
            askToShow.run();
            return Outcome.SHOWN;
        }
        BooleanSupplier alive = start.get();
        if (alive == null) {
            err.println("Unichat couldn't start its core.");
            return Outcome.FAILED;
        }
        deadline = clock.get().plus(PATIENCE);
        while (!runs.getAsBoolean()) {
            if (!alive.getAsBoolean()) {
                err.println("Unichat's core ended before it was ready: its log says why.");
                return Outcome.FAILED;
            }
            if (!clock.get().isBefore(deadline)) {
                err.println("Unichat's core didn't start within " + PATIENCE.toSeconds() + " s: its log says why.");
                return Outcome.FAILED;
            }
            pause.run();
        }
        return Outcome.WINDOW;
    }

    /**
     * Starts this program's own command with {@code --core}, as a list (no shell). Its output goes nowhere: it writes its
     * own log ({@link AppLog}), and a console this start leaves when the window ends mustn't hold it.
     */
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "this same program's own command from ProcessHandle.info(), with --core, as a list: no shell")
    private static @Nullable BooleanSupplier startCore() {
        List<String> self = app.unichat.support.SelfCommand.current();
        if (self.isEmpty()) {
            System.err.println("The core can't be started: the system doesn't say how this program was.");
            return null;
        }
        try {
            Process p = new ProcessBuilder(coreCommand(self))
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            return p::isAlive;
        } catch (IOException e) {
            System.err.println("The core couldn't start: " + e);
            return null;
        }
    }

    /** The core's command from this program's: the app's core launcher (its own JVM's options) when there is one, with --core. */
    static List<String> coreCommand(List<String> self) {
        return app.unichat.support.SelfCommand.withArguments(app.unichat.support.SelfCommand.launcher(self, CoreMain.LAUNCHER),
                List.of(CoreMain.ARGUMENT));
    }

    private static void pause() {
        try {
            Thread.sleep(100); // the launcher looks for its core every so often, until the deadline
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
