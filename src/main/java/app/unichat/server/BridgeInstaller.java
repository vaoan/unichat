package app.unichat.server;

import app.unichat.bridge.BridgePorts;
import app.unichat.bridge.ChatLimits;
import app.unichat.settings.Settings;
import app.unichat.support.Folders;
import app.unichat.support.I18n;
import app.unichat.support.Processes;
import app.unichat.support.Redactor;
import app.unichat.support.SafeFile;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/** Leaves a bridge ready to start: downloaded, with its config written and registered with the server. */
final class BridgeInstaller {
    /**
     * Bridges on the older mautrix framework (not bridgev2): no {@code -e} to write an example config and no login
     * API, so they log in through the bot chat.
     */
    static final Set<String> LEGACY_BRIDGES = Set.of("discord");

    /** Telegram only runs with the person's own keys (my.telegram.org). */
    record TelegramApi(String id, String hash) { }

    private final Path dir;
    private final BinaryStore store;
    private final Manifest manifest;
    private final Function<String, List<String>> program;
    private final Function<String, @Nullable String> settings;
    private final Duration retryAfter;
    /** This computer's name, which Telegram shows for its device; looked up only for Telegram (it may wait on the network). */
    private final java.util.function.Supplier<String> computer;
    /** How many times {@code -g} runs before its failure is the setup's. */
    static final int SETUP_TRIES = 3;
    static final Duration SETUP_RETRY = Duration.ofSeconds(1);

    BridgeInstaller(Path dir, BinaryStore store, Manifest manifest) {
        this(dir, store, manifest, b -> List.of(store.path(b).toString()));
    }

    /** {@code program}: the command that runs a bridge (tests use a child JVM). */
    BridgeInstaller(Path dir, BinaryStore store, Manifest manifest, Function<String, List<String>> program) {
        this(dir, store, manifest, program, key -> Settings.get().getString(key));
    }

    /** {@code settings}: a settings key's value or null, where the chat limits the person asked for are read. */
    BridgeInstaller(Path dir, BinaryStore store, Manifest manifest, Function<String, List<String>> program,
                    Function<String, @Nullable String> settings) {
        this(dir, store, manifest, program, settings, SETUP_RETRY, app.unichat.settings.ComputerName::get);
    }

    /**
     * {@code retryAfter}: the wait before a setup step that couldn't write its file is tried again (longer each time);
     * {@code computer}: this computer's name.
     */
    BridgeInstaller(Path dir, BinaryStore store, Manifest manifest, Function<String, List<String>> program,
                    Function<String, @Nullable String> settings, Duration retryAfter, java.util.function.Supplier<String> computer) {
        this.retryAfter = retryAfter;
        this.computer = computer;
        this.dir = dir;
        this.store = store;
        this.manifest = manifest;
        this.program = program;
        this.settings = settings;
    }

    /** {@code telegram} may be null for any other bridge, and without it Telegram can't be prepared. Blocking. */
    void prepare(String b, @Nullable String doublePuppetToken, String statusUrl, @Nullable TelegramApi telegram, Consumer<String> progress)
            throws IOException, InterruptedException {
        Manifest.Component c = manifest.bridge(b);
        if (c == null) throw new IOException(I18n.t("bridge.noPinnedVersion", b));
        if (!store.isInstalled(c)) {
            progress.accept(I18n.t("bridge.downloading", b));
            store.install(c);
        }
        Path bd = Files.createDirectories(dir.resolve(b));
        Folders.ownerOnlyIfItCan(bd); // what the bridge writes itself there (its database, its config) is the person's
        Path config = bd.resolve("config.yaml");
        adoptUnsaved(bd, config); // what an earlier run or start left
        if (!Files.exists(config)) generateConfig(b, bd, config);
        boolean isTelegram = b.equals("telegram");
        if (isTelegram && telegram == null) throw new IOException(I18n.t("bridge.telegramKeys"));
        TelegramApi keys = isTelegram ? telegram : null;
        int port = Objects.requireNonNull(BridgePorts.BRIDGE_PORTS.get(b), "every bridge the manifest pins has its port");
        BridgeConfig.rewrite(config, new BridgeConfig.Settings(b, port, LocalServer.DOMAIN,
                "@" + LocalServer.USER + ":" + LocalServer.DOMAIN, LocalServer.URL, bd, doublePuppetToken,
                keys == null ? null : keys.id(), keys == null ? null : keys.hash(), statusUrl, ChatLimits.parse(settings),
                isTelegram ? computer.get() : ""));
        Path reg = bd.resolve("registration.yaml");
        if (!Files.exists(reg)) generateRegistration(b, bd, config, reg);
        adoptUnsaved(bd, config);
        // The bridge writes these with the default mode (and -g puts the tokens in config.yaml): only the person's.
        byte[] registration = Files.readAllBytes(reg);
        SafeFile.replace(reg, registration, true);
        BridgeConfig.takeTokens(config, registration);
        SafeFile.replace(dir.resolve("appservices").resolve(b + ".yaml"), registration, true);
    }

    /**
     * {@code -g}: the registration, and its tokens in the config. A bridge that wrote its registration and then couldn't
     * save its config (Windows) is finished by the caller; one that wrote none (its config held for a moment by another
     * process, as Windows refuses a rename over a file open elsewhere) is tried again, a little later each time.
     */
    private void generateRegistration(String b, Path bd, Path config, Path reg) throws IOException, InterruptedException {
        List<String> generate = command(b, "-g", "-c", "config.yaml", "-r", "registration.yaml");
        for (int attempt = 1; ; attempt++) {
            Processes.Result r = finished(bd, generate);
            if (r.exit() == 0 || Files.exists(reg)) return;
            if (attempt == SETUP_TRIES) throw failure(generate, r);
            System.err.println("Bridge setup: " + name(generate) + " wrote no registration (exit " + r.exit() + "), tried again");
            adoptUnsaved(bd, config);
            Thread.sleep(retryAfter.multipliedBy(attempt).toMillis());
        }
    }

    private void generateConfig(String b, Path bd, Path config) throws IOException, InterruptedException {
        if (LEGACY_BRIDGES.contains(b)) {
            // Legacy bridges have no -e: given an empty config they fill in every default, then stop asking for
            // the homeserver (expected: the non-zero exit is ignored, the filled file is what we want).
            Files.writeString(config, "{}\n");
            runIgnoringExit(bd, command(b, "-c", "config.yaml"));
            adoptUnsaved(bd, config);
            if (Files.size(config) < 100) throw new IOException(I18n.t("bridge.noConfig", b));
            // That run logged to its default file (unfiltered); from now on it logs to stdout (Redactor).
            Folders.delete(bd.resolve("logs"));
        } else {
            run(bd, command(b, "-e", "-c", "config.yaml"));
        }
    }

    private List<String> command(String b, String... args) {
        List<String> cmd = new ArrayList<>(program.apply(b));
        cmd.addAll(List.of(args));
        return cmd;
    }

    private static void runIgnoringExit(Path workDir, List<String> cmd) throws IOException, InterruptedException {
        if (!Processes.quiet(cmd, workDir, 60).finished()) throw new IOException(I18n.t("bridge.timeout", name(cmd)));
    }

    /** Runs a bridge setup command; on failure its (redacted) output goes to the log and the error message. */
    private static void run(Path workDir, List<String> cmd) throws IOException, InterruptedException {
        Processes.Result r = finished(workDir, cmd);
        if (r.exit() != 0) throw failure(cmd, r);
    }

    /** A setup command's result once it ended, whatever its exit. */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a bridge's setup program from our install folder with fixed arguments, as a list, no shell")
    private static Processes.Result finished(Path workDir, List<String> cmd) throws IOException, InterruptedException {
        Processes.Result r = Processes.capture(new ProcessBuilder(cmd).directory(workDir.toFile()).redirectErrorStream(true), 60);
        if (!r.finished()) throw new IOException(I18n.t("bridge.timeout", name(cmd)));
        return r;
    }

    private static IOException failure(List<String> cmd, Processes.Result r) {
        String text = Redactor.redact(r.out().strip());
        System.err.println("Bridge setup failed (" + name(cmd) + ", exit " + r.exit() + "): " + text);
        String last = text.lines().reduce((a, b) -> b).orElse(I18n.t("bridge.noDetails"));
        return new IOException(I18n.t("bridge.setupFailed", name(cmd), last));
    }

    /**
     * Finishes a save of its config the bridge couldn't: it writes the new one beside it ({@code mautrix-config-<n>.yaml})
     * and renames it over {@code config.yaml}, which Windows refuses to several of them (the file they rename is still
     * open), so the defaults, secrets and tokens they made stayed there. The newest one becomes the config; all go.
     */
    static void adoptUnsaved(Path bd, Path config) throws IOException {
        Path newest = null;
        FileTime at = null;
        List<Path> left = new ArrayList<>();
        try (DirectoryStream<Path> unsaved = Files.newDirectoryStream(bd, "mautrix-config-*.yaml")) {
            for (Path p : unsaved) {
                FileTime t = Files.getLastModifiedTime(p);
                if (at == null || t.compareTo(at) > 0) {
                    newest = p;
                    at = t;
                }
                left.add(p);
            }
        }
        if (newest != null) SafeFile.replace(config, Files.readAllBytes(newest), true);
        for (Path p : left) Files.delete(p);
    }

    private static Path name(List<String> cmd) {
        return Path.of(cmd.get(0)).getFileName();
    }
}
