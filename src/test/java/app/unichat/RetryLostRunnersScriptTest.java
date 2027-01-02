package app.unichat;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * .github/scripts/retry-lost-runners.sh, which retry-lost-runners.yml runs on a finished build: GitHub cancelled macOS
 * jobs no runner took (2027-01-01/02, five runs), and a tag's release waited for a person's "Re-run failed jobs". Against
 * a fake {@code gh} serving GitHub's answers from files: the run, each attempt's jobs, each job's annotations; a POST
 * is written down and moves the fake to its next state, as a re-run would.
 */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "retry-lost-runners.yml runs it with bash on Linux; the test needs a POSIX shell")
class RetryLostRunnersScriptTest {
    private static final String REPO = "o/r";
    private static final String RERUN = "repos/o/r/actions/runs/7/rerun-failed-jobs";
    private static final String LOST = "[{\"message\":\"The job was not acquired by Runner of type hosted even after multiple attempts\"},"
            + "{\"message\":\"Due to capacity constraints, jobs targeting macOS arm64 runners may experience longer queue times.\"}]";
    @TempDir Path dir;

    @Test
    void aRunWhoseOnlyFailureIsALostJobIsReRunUntilItPasses() throws Exception {
        run(0, "completed", "failure", 1);
        jobs(0, 1, job(11, "cancelled"), job(12, "success"), job(13, "skipped"));
        annotations(0, 11, LOST);
        run(1, "completed", "success", 2);
        Result r = retry(Map.of());
        assertEquals(0, r.exit, r.said);
        assertEquals(List.of(RERUN), r.posts, r.said);
        assertTrue(r.said.contains("passed on attempt 2"), r.said);
    }

    @Test
    void aJobLostAgainIsReRunAgain() throws Exception {
        run(0, "completed", "failure", 1);
        jobs(0, 1, job(11, "cancelled"));
        annotations(0, 11, LOST);
        run(1, "completed", "failure", 2);
        jobs(1, 2, job(21, "cancelled"));
        annotations(1, 21, LOST);
        run(2, "completed", "success", 3);
        Result r = retry(Map.of());
        assertEquals(0, r.exit, r.said);
        assertEquals(List.of(RERUN, RERUN), r.posts, r.said);
    }

    @Test
    void itGivesUpAndFailsAfterTheLastAttempt() throws Exception {
        run(0, "completed", "failure", 1);
        jobs(0, 1, job(11, "cancelled"));
        annotations(0, 11, LOST);
        run(1, "completed", "failure", 2);
        jobs(1, 2, job(21, "cancelled"));
        annotations(1, 21, LOST);
        Result r = retry(Map.of("RETRY_MAX_ATTEMPTS", "2"));
        assertNotEquals(0, r.exit, r.said);
        assertEquals(List.of(RERUN), r.posts, r.said);
        assertTrue(r.said.contains("::error::") && r.said.contains("attempt 2 of 2"), r.said);
    }

    @Test
    void aRealFailureBesideALostJobIsLeftForAPerson() throws Exception {
        run(0, "completed", "failure", 1);
        jobs(0, 1, job(11, "cancelled"), job(12, "failure"));
        annotations(0, 11, LOST);
        annotations(0, 12, "[{\"message\":\"Process completed with exit code 1.\"}]");
        Result r = retry(Map.of());
        assertEquals(0, r.exit, r.said);
        assertEquals(List.of(), r.posts, r.said);
        assertTrue(r.said.contains("1 lost, 1 failed otherwise"), r.said);
    }

    @Test
    void aRunAPersonCancelledIsLeft() throws Exception {
        run(0, "completed", "cancelled", 1);
        jobs(0, 1, job(11, "cancelled"));
        annotations(0, 11, "[{\"message\":\"The run was canceled by @someone.\"},"
                + "{\"message\":\"Due to capacity constraints, jobs targeting macOS arm64 runners may experience longer queue times.\"}]");
        Result r = retry(Map.of());
        assertEquals(0, r.exit, r.said);
        assertEquals(List.of(), r.posts, r.said);
    }

    @Test
    void aPassingRunIsLeft() throws Exception {
        run(0, "completed", "success", 1);
        Result r = retry(Map.of());
        assertEquals(0, r.exit, r.said);
        assertEquals(List.of(), r.posts, r.said);
    }

    @Test
    void aRunThatNeverFinishesFailsAtItsDeadline() throws Exception {
        run(0, "in_progress", "null", 1);
        Result r = retry(Map.of("RETRY_WAIT_SECONDS", "1"));
        assertNotEquals(0, r.exit, r.said);
        assertEquals(List.of(), r.posts, r.said);
        assertTrue(r.said.contains("not completed after 1s"), r.said);
    }

    @Test
    void aReRunGitHubNeverStartsFailsAtItsDeadline() throws Exception {
        run(0, "completed", "failure", 1);
        jobs(0, 1, job(11, "cancelled"));
        annotations(0, 11, LOST);
        run(1, "completed", "failure", 1);
        Result r = retry(Map.of("RETRY_WAIT_SECONDS", "1"));
        assertNotEquals(0, r.exit, r.said);
        assertTrue(r.said.contains("not re-run after 1s"), r.said);
    }

    private static String job(int id, String conclusion) {
        return "{\"id\":" + id + ",\"conclusion\":\"" + conclusion + "\"}";
    }

    private void run(int state, String status, String conclusion, int attempt) throws IOException {
        String c = "null".equals(conclusion) ? "null" : "\"" + conclusion + "\"";
        answer(state, "repos/o/r/actions/runs/7", "{\"status\":\"" + status + "\",\"conclusion\":" + c + ",\"run_attempt\":" + attempt + "}");
    }

    private void jobs(int state, int attempt, String... jobs) throws IOException {
        answer(state, "repos/o/r/actions/runs/7/attempts/" + attempt + "/jobs?per_page=100", "{\"jobs\":[" + String.join(",", jobs) + "]}");
    }

    private void annotations(int state, int job, String json) throws IOException {
        answer(state, "repos/o/r/check-runs/" + job + "/annotations", json);
    }

    private void answer(int state, String path, String json) throws IOException {
        Path d = Files.createDirectories(dir.resolve("fake").resolve(String.valueOf(state)));
        Files.writeString(d.resolve(path.replaceAll("[/?=&]", "_")), json);
    }

    private record Result(int exit, String said, List<String> posts) {}

    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "the repo's own script, with a fake gh this test wrote")
    private Result retry(Map<String, String> env) throws IOException, InterruptedException {
        Path fake = Files.createDirectories(dir.resolve("fake"));
        Files.writeString(fake.resolve("state"), "0");
        Files.writeString(fake.resolve("posts"), "");
        Path bin = Files.createDirectories(dir.resolve("bin"));
        Path gh = bin.resolve("gh");
        // "gh api [-X POST] <path>": the current state's answer for the path; a POST is written down and moves the state on.
        Files.writeString(gh, """
                #!/bin/bash
                [ "$1" = api ] || exit 2; shift
                if [ "$1" = -X ]; then
                  echo "$3" >> "$FAKE/posts"; echo $(( $(cat "$FAKE/state") + 1 )) > "$FAKE/state"; exit 0
                fi
                cat "$FAKE/$(cat "$FAKE/state")/$(printf '%s' "$1" | tr '/?=&' '____')"
                """);
        assertTrue(gh.toFile().setExecutable(true), "the fake gh runs");
        ProcessBuilder pb = new ProcessBuilder("bash", Path.of(".github/scripts/retry-lost-runners.sh").toAbsolutePath().toString(), "7") // lgtm[java/relative-path-command] bash from PATH, as the workflow runs it
                .redirectErrorStream(true).redirectOutput(dir.resolve("said").toFile());
        pb.environment().put("PATH", bin + File.pathSeparator + pb.environment().get("PATH"));
        pb.environment().put("FAKE", fake.toString());
        pb.environment().put("GITHUB_REPOSITORY", REPO);
        pb.environment().put("RETRY_POLL_SECONDS", "0");
        pb.environment().putAll(env);
        Process p = app.unichat.support.Processes.withoutJvmNotes(pb).start();
        int exit = p.waitFor();
        String said = Files.readString(dir.resolve("said"));
        List<String> posts = Files.readAllLines(fake.resolve("posts")).stream().filter(l -> !l.isBlank()).toList();
        return new Result(exit, said, posts);
    }
}
