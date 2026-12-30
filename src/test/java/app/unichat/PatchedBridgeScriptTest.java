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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code native/patched-bridge.sh test} (and {@code module}, {@code module-test}), as natives.yml runs it, with a stand-in {@code go} that says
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

    /** A mautrix-go patch: its paths start at that module's root. */
    private static final String MODULE_PATCH = """
            --- a/portal.go
            +++ b/portal.go
            @@ -1 +1 @@
            -func tagsRoom() bool { return false }
            +func tagsRoom() bool { return true }
            """;

    /** A stand-in go for module: the bridge's go.mod resolves mautrix-go to $HAVE, downloaded in ./cache; edits logged. */
    private static final String MODULE_GO = """
            case "$*" in
              *'{{.Version}}'*) echo "$HAVE" ;;
              *'{{.Dir}}'*) echo "$PWD/../cache" ;;
              'mod download'*) ;;
              'mod edit'*) echo "$*" >> "$PWD/../edits" ;;
              *) exit 9 ;;
            esac""";

    @Test
    void aModulePatchGoesOnACopyOfThatVersionWhichGoModUses() throws IOException, InterruptedException {
        Path bridge = moduleCheckout();
        Result r = runIn(bridge, MODULE_GO, Map.of("HAVE", "v0.34.0"), "module", modulePatches().toString(), "v0.34.0", "first.patch");
        assertEquals(0, r.exit, r.said);
        assertEquals("func tagsRoom() bool { return true }\n", Files.readString(dir.resolve("mautrix-go/portal.go")));
        assertEquals("func tagsRoom() bool { return false }\n", Files.readString(dir.resolve("cache/portal.go")), "the cache is untouched");
        assertEquals("mod edit -replace maunium.net/go/mautrix=../mautrix-go\n", Files.readString(dir.resolve("edits")));
    }

    @Test
    void aModulePatchForAnotherVersionFailsBeforeAnything() throws IOException, InterruptedException {
        Path bridge = moduleCheckout();
        Result r = runIn(bridge, MODULE_GO, Map.of("HAVE", "v0.35.0"), "module", modulePatches().toString(), "v0.34.0", "first.patch");
        assertNotEquals(0, r.exit, r.said);
        assertTrue(r.said.contains("is v0.35.0 here, not v0.34.0"), r.said);
        assertFalse(Files.exists(dir.resolve("edits")), "go.mod left as it was");
    }

    @Test
    void aModulePatchThatDoesntApplyFails() throws IOException, InterruptedException {
        Path bridge = moduleCheckout();
        Files.writeString(dir.resolve("cache/portal.go"), "func tagsRoom() bool { return prev != nil }\n");
        Result r = runIn(bridge, MODULE_GO, Map.of("HAVE", "v0.34.0"), "module", modulePatches().toString(), "v0.34.0", "first.patch");
        assertNotEquals(0, r.exit, r.said);
        assertTrue(r.said.contains("doesn't apply"), r.said);
        assertFalse(Files.exists(dir.resolve("edits")), "go.mod left as it was");
    }

    @Test
    void aModulePatchsTestsRunAsMautrixGoPackagesFromTheBridge() throws IOException, InterruptedException {
        Path patches = Files.createDirectories(dir.resolve("go-patches"));
        Files.writeString(patches.resolve("first.patch"), PATCH.replace("b/ping_test.go", "b/bridgev2/ping_test.go"));
        Result r = runIn(dir, "echo \"$*\" > \"$PWD/args\"; echo '=== RUN   TestPingReply'", Map.of(),
                "module-test", patches.toString(), "first.patch");
        assertEquals(0, r.exit, r.said);
        String args = Files.readString(dir.resolve("args"));
        assertTrue(args.contains("-vet=off") && args.strip().endsWith(" maunium.net/go/mautrix/bridgev2"), args);
    }

    private Path moduleCheckout() throws IOException {
        Path cache = Files.createDirectories(dir.resolve("cache"));
        Files.writeString(cache.resolve("portal.go"), "func tagsRoom() bool { return false }\n");
        return Files.createDirectories(dir.resolve("src"));
    }

    private Path modulePatches() throws IOException {
        Path patches = Files.createDirectories(dir.resolve("go-patches"));
        Files.writeString(patches.resolve("first.patch"), MODULE_PATCH);
        return patches;
    }

    private record Result(int exit, String said) {}

    private Result run(String goSays) throws IOException, InterruptedException {
        Path patches = Files.createDirectories(dir.resolve("patches"));
        Files.writeString(patches.resolve("ping.patch"), PATCH);
        return runIn(dir, goSays, Map.of(), "test", patches.toString(), "ping.patch");
    }

    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "the repo's own script, with files this test wrote")
    private Result runIn(Path cwd, String goSays, Map<String, String> env, String... args) throws IOException, InterruptedException {
        Path bin = Files.createDirectories(dir.resolve("bin"));
        Path go = Files.writeString(bin.resolve("go"), "#!/bin/sh\n" + goSays + "\n");
        Files.setPosixFilePermissions(go, PosixFilePermissions.fromString("rwx------"));
        Path script = Path.of("native/patched-bridge.sh").toAbsolutePath();
        List<String> command = new ArrayList<>(List.of("bash", script.toString()));
        command.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(command) // lgtm[java/relative-path-command] bash from PATH, as the workflow runs it
                .directory(cwd.toFile()).redirectErrorStream(true);
        pb.environment().put("PATH", bin + File.pathSeparator + pb.environment().get("PATH"));
        pb.environment().put("TAGS", "goolm");
        pb.environment().putAll(env);
        Process p = app.unichat.support.Processes.withoutJvmNotes(pb).start();
        String said = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new Result(p.waitFor(), said);
    }
}
