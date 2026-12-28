package app.unichat.login;

import app.unichat.support.Folders;
import app.unichat.support.I18n;
import app.unichat.support.Os;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.jspecify.annotations.Nullable;

/**
 * The person's Chrome (or a browser built on it), run on an empty profile of its own with a debugging port: found,
 * started, and closed with its profile gone.
 */
final class ChromeProcess {
    /** Waits a while, or less once the sign-in is cancelled: true then. */
    @FunctionalInterface
    interface Pause {
        boolean of(Duration d) throws InterruptedException;
    }

    private final Path chrome;
    private final Path profile;
    private final boolean headless;
    private volatile @Nullable Process process;
    private volatile @Nullable ChromeTabs tabs;

    ChromeProcess(Path chrome, Path profile, boolean headless) {
        this.chrome = chrome;
        this.profile = profile;
        this.headless = headless;
    }

    /** Chrome, or a browser built on it, if there's one; null otherwise. */
    static @Nullable Path find() {
        for (Path p : candidates()) {
            if (Files.isExecutable(p)) return p;
        }
        return null;
    }

    @SuppressFBWarnings(value = "DMI_HARDCODED_ABSOLUTE_FILENAME", justification = "where Chrome, Edge and Brave install on a Mac, looked in to find the person's browser")
    static List<Path> candidates() {
        List<Path> out = new ArrayList<>();
        if (Os.windows()) {
            for (String env : List.of("ProgramFiles", "ProgramFiles(x86)", "LOCALAPPDATA")) {
                String base = System.getenv(env);
                if (base == null) continue;
                out.add(Path.of(base, "Google", "Chrome", "Application", "chrome.exe"));
                out.add(Path.of(base, "Microsoft", "Edge", "Application", "msedge.exe"));
                out.add(Path.of(base, "BraveSoftware", "Brave-Browser", "Application", "brave.exe"));
            }
        } else if (Os.mac()) {
            out.add(Path.of("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"));
            out.add(Path.of("/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge"));
            out.add(Path.of("/Applications/Brave Browser.app/Contents/MacOS/Brave Browser"));
        } else {
            for (String name : List.of("google-chrome", "google-chrome-stable", "chromium", "chromium-browser", "microsoft-edge", "brave-browser")) {
                out.add(Path.of("/usr/bin", name));
            }
        }
        return out;
    }

    /**
     * Never {@code --enable-automation} nor port 0, which makes {@code navigator.webdriver} true and has Google reject the browser
     * (measured: a chosen port leaves it false); nor {@code --use-mock-keychain}: the person's passkeys live behind the real one.
     */
    static List<String> command(Path chrome, Path profile, int port, boolean headless) {
        List<String> c = new ArrayList<>(List.of(chrome.toString(), "--user-data-dir=" + profile, "--remote-debugging-port=" + port,
                "--no-first-run", "--no-default-browser-check"));
        if (headless) c.addAll(List.of("--headless=new", "--disable-popup-blocking"));
        c.add(ChromeTabs.BLANK);
        return c;
    }

    /**
     * macOS charges a process's permissions to whoever started it, and Unichat doesn't declare Bluetooth: a child Chrome can't reach
     * the phone for a passkey. {@code open} makes it an app of its own, and {@code -W} keeps this process alive as long as Chrome.
     */
    static List<String> launched(List<String> command) {
        Path bundle = Path.of(command.get(0)).getParent();
        for (int up = 0; up < 2 && bundle != null; up++) bundle = bundle.getParent();
        if (bundle == null || !bundle.toString().endsWith(".app")) return command;
        List<String> out = new ArrayList<>(List.of("/usr/bin/open", "-n", "-W", "-a", bundle.toString(), "--args"));
        out.addAll(command.subList(1, command.size()));
        return out;
    }

    /**
     * Starts Chrome on a new empty profile and returns its debugging port once it answers; null when {@code cancelled}
     * before it started.
     */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "Chrome found at its install place, with our profile folder, a port and fixed flags, as a list, no shell")
    @Nullable ChromeTabs start(BooleanSupplier cancelled, Pause pause) throws IOException, InterruptedException {
        Folders.deleteQuietly(profile);
        Files.createDirectories(profile);
        int port = freePort();
        if (cancelled.getAsBoolean()) return null;
        Process started = new ProcessBuilder(launched(command(chrome, profile, port, headless)))
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        process = started;
        ChromeTabs t = new ChromeTabs(port);
        awaitDebugPort(started, t, cancelled, pause);
        tabs = t;
        return t;
    }

    /** Whether Chrome still runs; true before it started. */
    boolean alive() {
        Process p = process;
        return p == null || p.isAlive();
    }

    @SuppressFBWarnings(value = "UNENCRYPTED_SERVER_SOCKET", justification = "opened on 127.0.0.1 only to find a free port and closed at once; nothing is sent over it")
    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    private static void awaitDebugPort(Process started, ChromeTabs t, BooleanSupplier cancelled, Pause pause) throws IOException, InterruptedException {
        for (int i = 0; i < 200 && !cancelled.getAsBoolean() && started.isAlive(); i++) {
            try {
                var _ = t.get("/json/version");
                return;
            } catch (java.net.ConnectException notYet) {
                var _ = pause.of(Duration.ofMillis(100));
            }
        }
        if (cancelled.getAsBoolean()) throw new InterruptedException();
        throw new IOException(I18n.t("login.chrome.noStart"));
    }

    /** Chrome is asked first: on a Mac the process here is only {@code open}, and killing that leaves Chrome running. */
    @SuppressFBWarnings(value = "RV_RETURN_VALUE_IGNORED_NO_SIDE_EFFECT", justification = "Process.destroyForcibly kills the process; the Process it returns is the same one")
    void stop() throws InterruptedException {
        Process p = process;
        ChromeTabs t = tabs;
        if (p != null && p.isAlive()) {
            try {
                if (t != null) t.closeBrowser();
            } catch (IOException alreadyClosing) {
                // Chrome may close before answering; what's left is forced below.
            }
            if (!p.waitFor(5, TimeUnit.SECONDS)) {
                String mine = "--user-data-dir=" + profile;
                ProcessHandle.allProcesses()
                        .filter(h -> h.info().arguments().map(a -> List.of(a).contains(mine)).orElse(false))
                        .forEach(ProcessHandle::destroyForcibly);
                p.descendants().forEach(ProcessHandle::destroyForcibly);
                p.destroyForcibly();
                p.waitFor(5, TimeUnit.SECONDS);
            }
        }
        // The session lives there: gone even if a file resists at first (Chrome still closing it), and again at the next login.
        Folders.deleteQuietly(profile);
    }
}
