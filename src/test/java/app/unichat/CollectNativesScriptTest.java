package app.unichat;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * native/collect-natives.sh, which natives.yml's publish and smoke-windows run on what the jobs uploaded: merged, an
 * extra artifact holding another's file name silently replaced it in the release.
 */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "natives.yml runs it with bash on its runners; the test needs a POSIX shell")
class CollectNativesScriptTest {
    private static final List<String> WANT = List.of("tuwunel-darwin-arm64=tuwunel-darwin-arm64",
            "bridge-whatsapp-windows-amd64=mautrix-whatsapp-windows-amd64");
    @TempDir Path dir;

    @Test
    void whatEachJobBuiltIsCollected() throws Exception {
        artifact("tuwunel-darwin-arm64", "tuwunel-darwin-arm64");
        artifact("bridge-whatsapp-windows-amd64", "mautrix-whatsapp-windows-amd64");
        Result r = run(WANT);
        assertEquals(0, r.exit, r.said);
        assertEquals("tuwunel-darwin-arm64", Files.readString(dir.resolve("out/tuwunel-darwin-arm64")));
        assertEquals("mautrix-whatsapp-windows-amd64", Files.readString(dir.resolve("out/mautrix-whatsapp-windows-amd64")));
    }

    @Test
    void anArtifactNoJobShouldMakeFailsTheRun() throws Exception {
        artifact("tuwunel-darwin-arm64", "tuwunel-darwin-arm64");
        artifact("bridge-whatsapp-windows-amd64", "mautrix-whatsapp-windows-amd64");
        artifact("bridge-evil-windows-amd64", "tuwunel-darwin-arm64");
        Result r = run(WANT);
        assertNotEquals(0, r.exit, r.said);
        assertTrue(r.said.contains("unexpected artifact bridge-evil-windows-amd64"), r.said);
    }

    @Test
    void anArtifactCarryingAnotherFileFailsTheRun() throws Exception {
        artifact("tuwunel-darwin-arm64", "tuwunel-darwin-arm64");
        Path wa = artifact("bridge-whatsapp-windows-amd64", "mautrix-whatsapp-windows-amd64");
        Files.writeString(wa.resolve("tuwunel-windows-amd64"), "a swap");
        Result r = run(WANT);
        assertNotEquals(0, r.exit, r.said);
        assertFalse(Files.exists(dir.resolve("out/tuwunel-windows-amd64")), r.said);
    }

    @Test
    void aMissingArtifactFailsTheRun() throws Exception {
        artifact("tuwunel-darwin-arm64", "tuwunel-darwin-arm64");
        Result r = run(WANT);
        assertNotEquals(0, r.exit, r.said);
        assertTrue(r.said.contains("missing artifact bridge-whatsapp-windows-amd64"), r.said);
    }

    @Test
    void oneFileFromTwoArtifactsFailsTheRun() throws Exception {
        artifact("a", "same");
        artifact("b", "same");
        Result r = run(List.of("a=same", "b=same"));
        assertNotEquals(0, r.exit, r.said);
        assertTrue(r.said.contains("same came twice"), r.said);
    }

    private Path artifact(String name, String file) throws IOException {
        Path d = Files.createDirectories(dir.resolve("downloaded").resolve(name));
        Files.writeString(d.resolve(file), file);
        return d;
    }

    private record Result(int exit, String said) {}

    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "the repo's own script, with files this test wrote")
    private Result run(List<String> want) throws IOException, InterruptedException {
        Files.createDirectories(dir.resolve("downloaded"));
        List<String> command = new ArrayList<>(List.of("bash", Path.of("native/collect-natives.sh").toAbsolutePath().toString(),
                dir.resolve("downloaded").toString(), dir.resolve("out").toString()));
        command.addAll(want);
        ProcessBuilder pb = new ProcessBuilder(command).redirectErrorStream(true); // lgtm[java/relative-path-command] bash from PATH, as the workflow runs it
        Process p = app.unichat.support.Processes.withoutJvmNotes(pb).start();
        String said = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return new Result(p.waitFor(), said);
    }
}
