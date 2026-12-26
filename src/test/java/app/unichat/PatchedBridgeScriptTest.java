package app.unichat;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code native/patched-bridge.sh test}, as natives.yml's patch-tests job runs it, with a stand-in {@code go} that says
 * what {@code go test -v} would: a Test function a patch adds that never ran (renamed, behind a build tag) fails the
 * job instead of passing as "no tests to run".
 */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "natives.yml runs it with bash on Linux and macOS runners only")
class PatchedBridgeScriptTest {
    private static final String PATCH = """
            --- /dev/null
            +++ b/ping_test.go
            @@ -0,0 +1,3 @@
            +package main
            +
            +func TestPingReply(t *testing.T) {
            """;

    @TempDir
    Path dir;

    @Test
    void aPatchTestThatRanPasses() throws IOException, InterruptedException {
        Result r = run("echo '=== RUN   TestPingReply'; echo '--- PASS: TestPingReply (0.00s)'; echo ok");
        assertEquals(0, r.exit, r.said);
    }

    @Test
    void aPatchTestThatNeverRanFails() throws IOException, InterruptedException {
        Result r = run("echo 'testing: warning: no tests to run'; echo 'ok  go.mau.fi/x 0.01s [no tests to run]'");
        assertNotEquals(0, r.exit, r.said);
        assertTrue(r.said.contains("TestPingReply never ran"), r.said);
    }

    @Test
    void aFailingPatchTestFails() throws IOException, InterruptedException {
        Result r = run("echo '=== RUN   TestPingReply'; echo '--- FAIL: TestPingReply (0.00s)'; exit 1");
        assertNotEquals(0, r.exit, r.said);
    }

    private record Result(int exit, String said) {}

    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "the repo's own script, with files this test wrote")
    private Result run(String goSays) throws IOException, InterruptedException {
        Path patches = Files.createDirectories(dir.resolve("patches"));
        Files.writeString(patches.resolve("ping.patch"), PATCH);
        Path bin = Files.createDirectories(dir.resolve("bin"));
        Path go = Files.writeString(bin.resolve("go"), "#!/bin/sh\n" + goSays + "\n");
        Files.setPosixFilePermissions(go, PosixFilePermissions.fromString("rwx------"));
        Path script = Path.of("native/patched-bridge.sh").toAbsolutePath();
        ProcessBuilder pb = new ProcessBuilder("bash", script.toString(), "test", patches.toString(), "ping.patch") // lgtm[java/relative-path-command] bash from PATH, as the workflow runs it
                .directory(dir.toFile()).redirectErrorStream(true);
        pb.environment().put("PATH", bin + File.pathSeparator + pb.environment().get("PATH"));
        pb.environment().put("TAGS", "goolm");
        Process p = app.unichat.support.Processes.withoutJvmNotes(pb).start();
        String said = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new Result(p.waitFor(), said);
    }
}
