package app.unichat.web;

import app.unichat.Present;
import app.unichat.login.ChromeLogin;
import app.unichat.support.Folders;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

/**
 * A Chrome of the tests' own: headless (nothing on the person's screen), on a profile made for it and deleted after,
 * driven through its debugging socket ({@link app.unichat.support.DevTools}). Skips the test where there is no Chrome.
 */
public final class HeadlessChrome implements AutoCloseable {
    static final ObjectMapper JSON = new ObjectMapper();
    private static final String LISTENING = "DevTools listening on ";

    private final Process process;
    private final Path profile;
    private final HttpClient http = HttpClient.newHttpClient();
    private final URI browserSocket;

    private HeadlessChrome(Process process, Path profile, URI browserSocket) {
        this.process = process;
        this.profile = profile;
        this.browserSocket = browserSocket;
    }

    /** Starts one, and gives it once its debugging socket listens. */
    @SuppressFBWarnings(value = {"COMMAND_INJECTION", "OS_OPEN_STREAM", "RV_RETURN_VALUE_IGNORED_NO_SIDE_EFFECT"},
            justification = "the Chrome installed on this computer, with arguments of the test's own; its error stream is read to the end and closed by listening(); destroyForcibly kills it")
    public static HeadlessChrome start() throws IOException {
        Path chrome = Present.orSkip(ChromeLogin.findChrome(), "no Chrome on this computer");
        Path profile = Files.createTempDirectory("unichat-chrome");
        // Port 0: the browser chooses, and says which on its error stream.
        List<String> command = new java.util.ArrayList<>(List.of(chrome.toString(), "--headless=new", "--user-data-dir=" + profile,
                "--remote-debugging-port=0", "--no-first-run", "--no-default-browser-check", "--disable-gpu"));
        // CI's Ubuntu keeps unprivileged namespaces from Chrome's sandbox; the tests' Chrome opens only their own pages.
        if (!app.unichat.support.Os.mac() && !app.unichat.support.Os.windows()) command.add("--no-sandbox");
        command.add("about:blank");
        Process p = new ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        String socket;
        try {
            socket = listening(p);
        } catch (InterruptedException e) {
            Folders.deleteQuietly(profile);
            Thread.currentThread().interrupt(); // the test's limit: it ends as it would have
            throw new java.io.InterruptedIOException("Chrome never said it listens");
        }
        if (socket.isEmpty()) {
            p.destroyForcibly();
            Folders.deleteQuietly(profile);
            throw new IOException("Chrome ended before listening");
        }
        return new HeadlessChrome(p, profile, URI.create(socket));
    }

    /**
     * The socket {@code p} says it listens on ("" if it ends first). Its error stream is read on a thread of its own to
     * the end (a full pipe would stop Chrome), and the wait for that line is one an interrupt ends, which is how JUnit's
     * limit ends a test: a read of the stream can't be interrupted, and a Chrome that hung at start held a whole run.
     * Interrupted, the process and the ones it started are ended.
     */
    @SuppressFBWarnings(value = "RV_RETURN_VALUE_IGNORED_NO_SIDE_EFFECT", justification = "destroyForcibly kills the process; what it answers is the same one")
    static String listening(Process p) throws IOException, InterruptedException {
        CompletableFuture<String> said = new CompletableFuture<>();
        Thread.ofVirtual().name("chrome-stderr").start(() -> {
            try (BufferedReader err = new BufferedReader(new InputStreamReader(p.getErrorStream(), StandardCharsets.UTF_8))) {
                for (String line = err.readLine(); line != null; line = err.readLine()) {
                    if (line.startsWith(LISTENING)) said.complete(line.substring(LISTENING.length()).trim());
                }
            } catch (IOException ended) {
                // the process went
            }
            said.complete(""); // ended before it said so; once said, this changes nothing
        });
        try {
            return said.get();
        } catch (InterruptedException stopped) {
            p.descendants().forEach(ProcessHandle::destroyForcibly);
            p.destroyForcibly();
            throw stopped;
        } catch (ExecutionException cannotHappen) {
            throw new IllegalStateException(cannotHappen); // completed with a value only
        }
    }

    /** The process, for whoever checks that it ends. */
    public ProcessHandle handle() { return process.toHandle(); }

    /** The browser's own debugging socket. */
    public String browserSocket() { return browserSocket.toString(); }

    /** Its profile, deleted when it ends. */
    public Path profile() { return profile; }

    /** Its first tab. */
    public WebPage page() throws IOException, InterruptedException {
        URI list = URI.create("http://" + browserSocket.getAuthority() + "/json/list");
        String body = http.send(HttpRequest.newBuilder(list).build(), HttpResponse.BodyHandlers.ofString()).body();
        String tab = "";
        for (JsonNode t : JSON.readTree(body)) {
            if ("page".equals(t.path("type").asText())) {
                tab = t.path("webSocketDebuggerUrl").asText();
                break;
            }
        }
        return new WebPage(http, tab, browserSocket.toString());
    }

    /** A new tab of its own (its own session storage: another window). */
    public WebPage newPage() throws IOException, InterruptedException {
        String id;
        try (app.unichat.support.DevTools b = app.unichat.support.DevTools.connect(http, browserSocket.toString())) {
            JsonNode r = JSON.readTree(b.call("{\"id\":1,\"method\":\"Target.createTarget\",\"params\":{\"url\":\"about:blank\"}}"));
            id = r.path("result").path("targetId").asText();
        }
        return new WebPage(http, "ws://" + browserSocket.getAuthority() + "/devtools/page/" + id, browserSocket.toString());
    }

    /** Ends the process and every one it started, and deletes the profile. */
    @Override
    @SuppressFBWarnings(value = "RV_RETURN_VALUE_IGNORED_NO_SIDE_EFFECT", justification = "destroyForcibly kills the process; what it answers is the same one")
    public void close() {
        List<ProcessHandle> all = process.descendants().toList();
        all.forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        try {
            process.waitFor();
            for (ProcessHandle h : all) h.onExit().get();
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt(); // JUnit's limit: the profile still goes
        } catch (java.util.concurrent.ExecutionException cannotHappen) {
            throw new IllegalStateException(cannotHappen); // onExit never fails
        }
        http.shutdownNow();
        Folders.deleteQuietly(profile);
    }
}
