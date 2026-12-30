package app.unichat.server;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.io.IOException;

/**
 * Child process for SupervisorTest: "run" stays up until its input closes (it's stopped, or the JVM that started it
 * is gone), "crash" exits with an error at once, "env &lt;NAME&gt;" prints that environment variable, "env-crash &lt;NAME&gt;" prints it and exits with an error; a second argument is printed. "chatty &lt;port&gt;" writes 1 MB to
 * its output (far more than a pipe holds), connects to the test on that port to say so, waits until the test hangs
 * up and prints "after". "bridge ..." and "broken-bridge ..." are a bridge's setup commands, for BridgeInstallerTest; "stuck-bridge ..." is
 * one that can't put a new config in place of its own (several on Windows): it leaves it beside, as mautrix-config-&lt;n&gt;.yaml;
 * "busy-bridge ..." one whose first -g finds its config held by another process and writes no registration.
 * "polite" says "goodbye" when asked to end (SIGTERM) and ends; "stubborn" says "asked to end" and goes on, as a server
 * still busy would, until it's killed. "parent" starts a "linger" child (which only ends when asked or killed), says
 * "child &lt;pid&gt;", and is polite.
 */
public final class FakeService {
    @SuppressFBWarnings(value = "UNENCRYPTED_SOCKET", justification = "a fake on 127.0.0.1, inside the test")
    public static void main(String[] args) throws IOException {
        if (args.length > 0 && args[0].endsWith("bridge")) {
            bridgeSetup(args);
            return;
        }
        if (args.length > 0) beforeStarting(args[0]);
        System.out.println("started");
        if (args.length > 1 && args[0].startsWith("env")) System.out.println("env " + args[1] + "=" + System.getenv(args[1]));
        if (args.length > 1 && !args[0].equals("chatty") && !args[0].startsWith("env")) System.out.println(args[1]);
        System.out.flush();
        if (args.length > 0 && (args[0].equals("crash") || args[0].equals("env-crash"))) System.exit(3);
        if (args.length > 1 && args[0].equals("chatty")) {
            String line = "x".repeat(1023);
            for (int i = 0; i < 1024; i++) System.out.println(line);
            System.out.flush();
            try (java.net.Socket test = new java.net.Socket(java.net.InetAddress.getLoopbackAddress(), app.unichat.Present.of(app.unichat.support.Numbers.intOf(args[1])))) {
                test.getInputStream().transferTo(java.io.OutputStream.nullOutputStream()); // until the test hangs up
                System.out.println("after");
                System.out.flush();
                if (System.out.checkError()) System.exit(5);
            } catch (IOException e) {
                System.exit(4);
            }
        }
        System.in.transferTo(java.io.OutputStream.nullOutputStream()); // nobody writes to it: this ends when the input closes
    }

    /** What the ending modes set up before saying "started". */
    private static void beforeStarting(String mode) throws IOException {
        if (mode.equals("linger")) linger();
        if (mode.equals("parent")) System.out.println("child " + startChild());
        if (mode.equals("polite") || mode.equals("stubborn") || mode.equals("parent")) answerTheAskToEnd(!mode.equals("stubborn"));
    }

    /** Stays until it's asked to end or killed: not its input, which ends with its parent. */
    private static void linger() {
        try {
            new java.util.concurrent.CountDownLatch(1).await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** A "linger" child, its output nowhere: the pid. */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "this same test JVM's java and class path, as a list, no shell")
    private static long startChild() throws IOException {
        String java = ProcessHandle.current().info().command().orElse("java");
        return new ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), FakeService.class.getName(), "linger")
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectErrorStream(true).start().pid();
    }

    /**
     * What it does when asked to end: says so, then ends ({@code polite}) or goes on. Its "started" comes after this is set.
     * {@code sun.misc.Signal} through reflection: javac's warning on it can't be suppressed, and the build fails on warnings.
     */
    @SuppressFBWarnings(value = "DM_EXIT", justification = "a fake service process that ends as a real one would (as its NOPMD says)")
    private static void answerTheAskToEnd(boolean polite) {
        try {
            Class<?> signal = Class.forName("sun.misc.Signal");
            Class<?> handler = Class.forName("sun.misc.SignalHandler");
            Object answer = java.lang.reflect.Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(), new Class<?>[] {handler}, (self, m, a) -> {
                if (m.getName().equals("handle")) {
                    System.out.println(polite ? "goodbye" : "asked to end");
                    System.out.flush();
                    if (polite) System.exit(0); // NOPMD: DoNotTerminateVM, a fake service process that ends as a real one would
                    return null;
                }
                return switch (m.getName()) {
                    case "hashCode" -> System.identityHashCode(self);
                    case "equals" -> a != null && self == a[0];
                    default -> "ask-to-end handler";
                };
            });
            signal.getMethod("handle", signal, handler).invoke(null, signal.getConstructor(String.class).newInstance("TERM"), answer);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("no SIGTERM handler here", e);
        }
    }

    /**
     * A setup step of a bridge that can't rename over its config: the registration is written, the config it would have
     * saved stays beside it (twice for {@code -g}: when it loaded the config, then with the tokens), and it fails.
     */
    @SuppressFBWarnings(value = "DM_EXIT", justification = "a fake service process that exits as a real one would (as its NOPMD says)")
    private static void stuckSetup(java.nio.file.Path here, boolean registration) throws IOException {
        var config = BridgeConfig.read(java.nio.file.Files.readString(here.resolve("config.yaml")));
        BridgeConfig.obj(config, "/provisioning").put("shared_secret", "made-once");
        if (!registration) { // a legacy bridge filling in an empty config: every default
            BridgeConfig.obj(config, "/homeserver").put("address", "http://example.localhost:8008");
            BridgeConfig.obj(config, "/bridge").put("startup_private_channel_create_limit", 5);
            BridgeConfig.obj(config, "/appservice/database").put("type", "postgres");
            BridgeConfig.obj(config, "/bridge/backfill/forward_limits/initial").put("dm", 0);
        }
        java.nio.file.Path loaded = here.resolve("mautrix-config-11.yaml");
        java.nio.file.Files.write(loaded, BridgeConfig.YAML.writeValueAsBytes(config));
        java.nio.file.Files.setLastModifiedTime(loaded, java.nio.file.attribute.FileTime.fromMillis(1_000_000));
        if (registration) {
            java.nio.file.Files.writeString(here.resolve("registration.yaml"), "as_token: made\nhs_token: made-too\n");
            BridgeConfig.obj(config, "/appservice").put("as_token", "made").put("hs_token", "made-too");
            java.nio.file.Files.write(here.resolve("mautrix-config-7.yaml"), BridgeConfig.YAML.writeValueAsBytes(config));
        }
        System.out.println("Failed to save config: rename mautrix-config-7.yaml config.yaml: The process cannot access the file");
        System.exit(22); // NOPMD: DoNotTerminateVM, a fake service process that exits as a real one would
    }

    /** Works in its current folder, like a bridge: writes what it's asked for and leaves a line per call in calls.txt. */
    @SuppressFBWarnings(value = "DM_EXIT", justification = "a fake service process that exits as a real one would (as its NOPMD says)")
    private static void bridgeSetup(String[] args) throws IOException {
        java.nio.file.Path here = java.nio.file.Path.of("").toAbsolutePath();
        java.nio.file.Files.writeString(here.resolve("calls.txt"), String.join(" ", args).substring(args[0].length()).strip() + "\n",
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        if (args[0].equals("broken-bridge")) {
            System.out.println("first line");
            System.out.println("no database here");
            System.exit(7); // NOPMD: DoNotTerminateVM, a fake service process that exits as a real one would
        }
        String flag = args[1];
        if (args[0].equals("stuck-bridge") && !flag.equals("-e")) {
            stuckSetup(here, flag.equals("-g"));
            return;
        }
        java.nio.file.Path once = here.resolve("busy-once");
        if (args[0].equals("busy-bridge") && flag.equals("-g") && !java.nio.file.Files.exists(once)) {
            // Its config held for a moment by another process (a start of its own, a virus scan): no registration yet.
            java.nio.file.Files.writeString(once, "");
            System.out.println("Failed to save config: rename mautrix-config-3.yaml config.yaml: The process cannot access the file "
                    + "because it is being used by another process.");
            System.exit(22); // NOPMD: DoNotTerminateVM, a fake service process that exits as a real one would
        }
        if (flag.equals("-e")) {
            java.nio.file.Files.writeString(here.resolve("config.yaml"), """
                    network:
                        some_network_key: 1
                        initial_chat_sync_count: 500
                        thread_backfill:
                            batch_count: 3
                    homeserver:
                        address: http://example.localhost:8008
                    appservice:
                        address: http://localhost:29318
                    bridge:
                        permissions:
                            example.com: user
                    database:
                        type: postgres
                    """);
        } else if (flag.equals("-g")) {
            java.nio.file.Files.writeString(here.resolve("registration.yaml"), "as_token: fake\n");
        } else {
            // A legacy bridge fills in its config, logs to a file of its own, then stops asking for the homeserver.
            java.nio.file.Files.writeString(here.resolve("config.yaml"), """
                    homeserver:
                        address: http://example.localhost:8008
                    appservice:
                        database:
                            type: postgres
                    bridge:
                        startup_private_channel_create_limit: 5
                        backfill:
                            forward_limits:
                                initial:
                                    dm: 0
                    """);
            java.nio.file.Files.createDirectories(here.resolve("logs"));
            java.nio.file.Files.writeString(here.resolve("logs/first.log"), "unfiltered");
            System.exit(1); // NOPMD: DoNotTerminateVM, as above
        }
    }
}
