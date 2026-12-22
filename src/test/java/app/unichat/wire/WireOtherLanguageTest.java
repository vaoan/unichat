package app.unichat.wire;

import app.unichat.Present;
import app.unichat.service.ChatService;
import app.unichat.service.MockChatService;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Another window, in another language (Python, its standard library alone), drives the same core through the same protocol. */
class WireOtherLanguageTest {
    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "python3 runs the test's own script with the test's own server's address")
    void aPythonWindowListsSendsAndHears(@TempDir Path dir) throws Exception {
        Path python = Present.orSkip(app.unichat.support.BundledTools.onPath("python3"), "no python3 here");
        Path script = dir.resolve("client.py");
        try (InputStream in = Present.of(WireOtherLanguageTest.class.getResourceAsStream("client.py"))) {
            Files.write(script, in.readAllBytes());
        }
        ChatService svc = new MockChatService();
        svc.start();
        try (WireServer core = WireServer.start(CoreRoles.window(svc, null))) {
            Process p = new ProcessBuilder(python.toString(), "-I", script.toString(), core.address().toString(), core.token(),
                    Path.of(Contract.FILE).toAbsolutePath().toString())
                    .redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(0, p.waitFor(), out);
            List<String> lines = out.lines().toList();
            String firstTitle = svc.chats().getFirst().title();
            assertEquals("chats " + svc.chats().size(), lines.get(0), out);
            assertEquals("title " + firstTitle, lines.get(1), out);
            assertEquals("heard True", lines.get(2), out);
            assertEquals("last hola desde Python", lines.get(3), out);
            assertTrue(lines.get(4).startsWith("language "), out);
            assertEquals("hola desde Python", svc.messages(svc.chats().getFirst().id()).getLast().body(), "the core's own");
        } finally {
            svc.stop();
        }
    }
}
