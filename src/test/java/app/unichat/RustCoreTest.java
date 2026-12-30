package app.unichat;

import app.unichat.service.MockChatService;
import app.unichat.wire.CoreRoles;
import app.unichat.wire.RemoteCore;
import app.unichat.wire.WireClient;
import app.unichat.wire.WireServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class RustCoreTest {

    /** With the binary named: a window speaks to the Rust core, a port of its own, and gets the Java core's answers. */
    @Test
    void aWindowGetsTheJavaCoresAnswersThroughTheRustCore() throws IOException {
        String binary = Objects.requireNonNullElse(RustCore.binary(), "");
        assumeTrue(!binary.isEmpty(), "-Dunichat.rustCore names no binary");
        MockChatService svc = new MockChatService();
        try (WireServer server = WireServer.start(CoreRoles.full(svc));
             RustCore rust = RustCore.start(binary, server.address());
             RemoteCore core = RemoteCore.use(WireClient.connect(rust.address(), server.token()))) {
            assertNotEquals(server.address().getPort(), rust.address().getPort());
            assertEquals(svc.chats().size(), core.chat().chats().size());
        }
    }

    /**
     * The Rust core answers what it reads as the Java core would only if the Java core reads at least as much: a call
     * the Java core refuses as too big (413) must be one the Rust core doesn't read.
     */
    @Test
    void theJavaCoreReadsEveryCallTheRustCoreReads() {
        assertTrue(WireServer.Limits.DEFAULT.bodyBytes() >= RustCore.READ_LIMIT, String.valueOf(WireServer.Limits.DEFAULT));
    }

    /** A core that ends without its tally, or ends badly, proves nothing: closing it fails. */
    @Test
    void aCoreThatWritesNoTallyOrEndsBadlyFailsTheTestThatEndsIt(@TempDir Path dir) throws IOException {
        assumeTrue(!System.getProperty("os.name").startsWith("Windows"), "a shell script stands in for the binary");
        for (String end : List.of("cat > /dev/null", "cat > /dev/null; exit 3")) {
            Path fake = dir.resolve("fake-core");
            Files.writeString(fake, "#!/bin/sh\necho listening http://127.0.0.1:9/\nexec 1>&-\n" + end + "\n");
            Files.setPosixFilePermissions(fake, PosixFilePermissions.fromString("rwx------"));
            AssertionError e = assertThrows(AssertionError.class, () -> {
                try (RustCore rust = RustCore.start(fake.toString(), java.net.URI.create("http://127.0.0.1:1/"))) {
                    assertTrue(rust.told().isEmpty(), "nothing told before it ends");
                }
            });
            assertTrue(String.valueOf(e.getMessage()).matches("the Rust core (wrote no tally|ended with 3.*)"), e.getMessage());
        }
    }

    /** Of its tally, only a method it says it ports, forwarded, is one that reached the Java core. */
    @Test
    void aPortedMethodForwardedIsOneThatReachedTheJavaCore() {
        List<String> tally = List.of("ported texts.text", "answered texts.text 4", "forwarded chat.chats 2",
                "asked texts.language 4", "forwarded ? 1", "deferred texts.text 2", "unread ? 1");
        assertEquals(List.of(), RustCore.reachedJava(tally));
        assertEquals(List.of("forwarded texts.text 1"), RustCore.reachedJava(
                List.of("ported texts.text", "forwarded texts.text 1", "forwarded texts.language 2")));
        assertEquals(List.of(), RustCore.reachedJava(List.of("forwarded texts.text 1")), "not ported: it goes on");
    }

    /** A program that doesn't say where it listens is no Rust core: refused, and not left running. */
    @Test
    void aProgramThatDoesntSayWhereItListensIsRefused(@TempDir Path dir) throws IOException {
        assumeTrue(!System.getProperty("os.name").startsWith("Windows"), "a shell script stands in for the binary");
        Path fake = dir.resolve("fake-core");
        Files.writeString(fake, "#!/bin/sh\necho hello\nsleep 30\n");
        Files.setPosixFilePermissions(fake, PosixFilePermissions.fromString("rwx------"));
        IOException e = assertThrows(IOException.class,
                () -> RustCore.start(fake.toString(), java.net.URI.create("http://127.0.0.1:1/")).close());
        assertTrue(String.valueOf(e.getMessage()).contains("didn't say where it listens"), e.getMessage());
    }
}
