package app.unichat;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * .github/scripts/retry-lost-runners.sh, which retry-lost-runners.yml runs on a finished build: GitHub cancelled macOS
 * jobs no runner took (2027-01-01/02, five runs), and a tag's release waited for a person's "Re-run failed jobs". Against
 * a fake {@code gh} serving GitHub's answers from files (the run, each attempt's jobs, each job's annotations): a re-run
 * or a dispatch is written down, and a re-run moves the fake to its next state, as GitHub would.
 */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "retry-lost-runners.yml runs it with bash on Linux; the test needs a POSIX shell")
class RetryLostRunnersScriptTest {
    private static final String RERUN = "api -X POST repos/o/r/actions/runs/7/rerun-failed-jobs";
    private static final String BUILD = ".github/workflows/build.yml";
    private static final String LOST = "[{\"message\":\"The job was not acquired by Runner of type hosted even after multiple attempts\"},"
            + "{\"message\":\"Due to capacity constraints, jobs targeting macOS arm64 runners may experience longer queue times.\"}]";
    @TempDir Path dir;
    private Path fake;

    @BeforeEach
    void fakeGh() throws IOException {
        fake = Files.createDirectories(dir.resolve("fake"));
        Files.writeString(fake.resolve("state"), "0");
        Files.writeString(fake.resolve("calls"), "");
    }

    @Test
    void aRunWhoseOnlyFailureIsALostJobIsReRunAndLookedAtAgain() throws Exception {
        run(0, "completed", "failure", 1);
        jobs(0, 1, lostJob(11), ranJob(12, "success"), "{\"id\":13,\"conclusion\":\"skipped\",\"steps\":[],\"runner_id\":0}");
        annotations(0, 11, LOST);
        Result r = retry(Map.of(), "7");
        assertEquals(0, r.exit, r.said);
        assertEquals(List.of(RERUN, next(1, 0)), r.calls, r.said);
    }

    @Test
    void theNextLookWaitsForTheReRunThenSeesItPass() throws Exception {
        // What GitHub may still say just after the re-run was asked for (the path check and the wait's first read), then the re-run.
        runOnce(0, "completed", "failure", 1, 1);
        runOnce(0, "completed", "failure", 1, 2);
        runOnce(0, "in_progress", "null", 2, 3);
        run(0, "completed", "success", 2);
        Result r = retry(Map.of(), "7", "1", "0");
        assertEquals(0, r.exit, r.said);
        assertEquals(List.of(), r.calls, r.said);
        assertTrue(r.said.contains("passed on attempt 2"), r.said);
    }

    @Test
    void aJobLostAgainIsReRunAgain() throws Exception {
        run(0, "completed", "failure", 2);
        jobs(0, 2, lostJob(21));
        annotations(0, 21, LOST);
        Result r = retry(Map.of(), "7", "1", "0");
        assertEquals(0, r.exit, r.said);
        assertEquals(List.of(RERUN, next(2, 0)), r.calls, r.said);
    }

    @Test
    void itGivesUpAndFailsOnTheLastAttempt() throws Exception {
        run(0, "completed", "failure", 2);
        jobs(0, 2, lostJob(21));
        annotations(0, 21, LOST);
        Result r = retry(Map.of("RETRY_MAX_ATTEMPTS", "2"), "7", "1", "0");
        assertNotEquals(0, r.exit, r.said);
        assertEquals(List.of(), r.calls, r.said);
        assertTrue(r.said.contains("::error::") && r.said.contains("attempt 2 of 2"), r.said);
    }

    @Test
    void aRealFailureBesideALostJobIsLeftForAPerson() throws Exception {
        run(0, "completed", "failure", 1);
        jobs(0, 1, lostJob(11), ranJob(12, "failure"));
        annotations(0, 11, LOST);
        annotations(0, 12, "[{\"message\":\"Process completed with exit code 1.\"}]");
        Result r = retry(Map.of(), "7");
        assertEquals(0, r.exit, r.said);
        assertEquals(List.of(), r.calls, r.said);
        assertTrue(r.said.contains("1 lost, 1 failed otherwise"), r.said);
    }

    /** A job that ran can write any annotation itself: only one that never began counts. */
    @Test
    void aJobThatRanAndWroteTheAnnotationItselfIsNotLost() throws Exception {
        run(0, "completed", "cancelled", 1);
        jobs(0, 1, ranJob(11, "cancelled"));
        annotations(0, 11, LOST);
        Result r = retry(Map.of(), "7");
        assertEquals(0, r.exit, r.said);
        assertEquals(List.of(), r.calls, r.said);
    }

    @Test
    void aRunAPersonCancelledIsLeft() throws Exception {
        run(0, "completed", "cancelled", 1);
        jobs(0, 1, lostJob(11));
        annotations(0, 11, "[{\"message\":\"The run was canceled by @someone.\"},"
                + "{\"message\":\"Due to capacity constraints, jobs targeting macOS arm64 runners may experience longer queue times.\"}]");
        Result r = retry(Map.of(), "7");
        assertEquals(0, r.exit, r.said);
        assertEquals(List.of(), r.calls, r.said);
    }

    /** Any workflow can call itself "build": only the build's own file is re-run, and a dispatch for another never waits. */
    @Test
    void aRunOfAnotherWorkflowIsLeft() throws Exception {
        answer(0, "repos/o/r/actions/runs/7", "{\"status\":\"completed\",\"conclusion\":\"failure\",\"run_attempt\":1,"
                + "\"path\":\".github/workflows/x.yml\"}", "");
        jobs(0, 1, lostJob(11));
        annotations(0, 11, LOST);
        Result r = retry(Map.of(), "7");
        assertEquals(0, r.exit, r.said);
        assertEquals(List.of(), r.calls, r.said);
    }

    @Test
    void aDispatchForAnotherWorkflowsRunNeverWaits() throws Exception {
        answer(0, "repos/o/r/actions/runs/7", "{\"status\":\"in_progress\",\"conclusion\":null,\"run_attempt\":1,"
                + "\"path\":\".github/workflows/x.yml\"}", "");
        Result r = retry(Map.of("RETRY_WAIT_SECONDS", "1"), "7");
        assertEquals(0, r.exit, r.said);
        assertEquals(List.of(), r.calls, r.said);
        assertTrue(r.said.contains("is not .github/workflows/build.yml"), r.said);
    }

    @Test
    void aPassingRunIsLeft() throws Exception {
        run(0, "completed", "success", 1);
        Result r = retry(Map.of(), "7");
        assertEquals(0, r.exit, r.said);
        assertEquals(List.of(), r.calls, r.said);
    }

    @Test
    void aRunStillGoingAtTheDeadlineIsHandedToANewLook() throws Exception {
        run(0, "in_progress", "null", 2);
        Result r = retry(Map.of("RETRY_WAIT_SECONDS", "1"), "7", "1", "0");
        assertEquals(0, r.exit, r.said);
        assertEquals(List.of(next(1, 1)), r.calls, r.said);
    }

    @Test
    void aRunThatNeverFinishesFailsAfterItsLastWait() throws Exception {
        run(0, "in_progress", "null", 2);
        Result r = retry(Map.of("RETRY_WAIT_SECONDS", "1", "RETRY_MAX_WAITS", "2"), "7", "1", "2");
        assertNotEquals(0, r.exit, r.said);
        assertEquals(List.of(), r.calls, r.said);
        assertTrue(r.said.contains("::error::") && r.said.contains("after 3 waits of 1s"), r.said);
    }

    @Test
    void anIdThatIsNotANumberNeverReachesTheApi() throws Exception {
        Result r = retry(Map.of(), "1/../../..");
        assertNotEquals(0, r.exit, r.said);
        assertTrue(r.said.contains("not a number"), r.said);
        assertEquals(List.of(), r.calls, r.said);
    }

    private static String next(int after, int waits) {
        return "workflow run retry-lost-runners.yml -R o/r --ref main -f run_id=7 -f after=" + after + " -f waits=" + waits;
    }

    /** Cancelled with no step run and no runner: what GitHub's own lost jobs look like. */
    private static String lostJob(int id) {
        return "{\"id\":" + id + ",\"conclusion\":\"cancelled\",\"steps\":[],\"runner_id\":0}";
    }

    private static String ranJob(int id, String conclusion) {
        return "{\"id\":" + id + ",\"conclusion\":\"" + conclusion + "\",\"steps\":[{\"name\":\"Set up job\"}],\"runner_id\":1000011493}";
    }

    private void run(int state, String status, String conclusion, int attempt) throws IOException {
        answer(state, "repos/o/r/actions/runs/7", runJson(status, conclusion, attempt), "");
    }

    /** An answer served once, before the state's lasting one, in the order of their numbers. */
    private void runOnce(int state, String status, String conclusion, int attempt, int order) throws IOException {
        answer(state, "repos/o/r/actions/runs/7", runJson(status, conclusion, attempt), ".once" + order);
    }

    private static String runJson(String status, String conclusion, int attempt) {
        String c = "null".equals(conclusion) ? "null" : "\"" + conclusion + "\"";
        return "{\"status\":\"" + status + "\",\"conclusion\":" + c + ",\"run_attempt\":" + attempt + ",\"path\":\"" + BUILD + "\"}";
    }

    private void jobs(int state, int attempt, String... jobs) throws IOException {
        answer(state, "repos/o/r/actions/runs/7/attempts/" + attempt + "/jobs?per_page=100", "{\"jobs\":[" + String.join(",", jobs) + "]}", "");
    }

    private void annotations(int state, int job, String json) throws IOException {
        answer(state, "repos/o/r/check-runs/" + job + "/annotations", json, "");
    }

    private void answer(int state, String path, String json, String suffix) throws IOException {
        Path d = Files.createDirectories(fake.resolve(String.valueOf(state)));
        Files.writeString(d.resolve(path.replaceAll("[/?=&]", "_") + suffix), json);
    }

    private record Result(int exit, String said, List<String> calls) {}

    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "the repo's own script, with a fake gh this test wrote")
    private Result retry(Map<String, String> env, String... args) throws IOException, InterruptedException {
        Path bin = Files.createDirectories(dir.resolve("bin"));
        Path gh = bin.resolve("gh");
        // "gh api <path>": the state's first one-time answer for the path if one is left (.once1, .once2, …), else its
        // lasting one. A POST or a "gh workflow run" is written down; a POST moves the state on.
        Files.writeString(gh, """
                #!/bin/bash
                if [ "$1" = workflow ] || [ "$2" = -X ]; then echo "$*" >> "$FAKE/calls"; fi
                [ "$1" = api ] || exit 0
                if [ "$2" = -X ]; then echo $(( $(cat "$FAKE/state") + 1 )) > "$FAKE/state"; exit 0; fi
                f="$FAKE/$(cat "$FAKE/state")/$(printf '%s' "$2" | tr '/?=&' '____')"
                for once in "$f".once*; do
                  if [ -f "$once" ]; then cat "$once"; rm "$once"; exit 0; fi
                done
                cat "$f"
                """);
        assertTrue(gh.toFile().setExecutable(true), "the fake gh runs");
        List<String> command = new ArrayList<>(List.of("bash", Path.of(".github/scripts/retry-lost-runners.sh").toAbsolutePath().toString()));
        command.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(command) // lgtm[java/relative-path-command] bash from PATH, as the workflow runs it
                .redirectErrorStream(true).redirectOutput(dir.resolve("said").toFile());
        pb.environment().put("PATH", bin + File.pathSeparator + pb.environment().get("PATH"));
        pb.environment().put("FAKE", fake.toString());
        pb.environment().put("GITHUB_REPOSITORY", "o/r");
        pb.environment().put("GITHUB_REF_NAME", "main");
        pb.environment().put("RETRY_POLL_SECONDS", "0");
        pb.environment().putAll(env);
        Process p = app.unichat.support.Processes.withoutJvmNotes(pb).start();
        int exit = p.waitFor();
        String said = Files.readString(dir.resolve("said"));
        List<String> calls = Files.readAllLines(fake.resolve("calls")).stream().filter(l -> !l.isBlank()).toList();
        return new Result(exit, said, calls);
    }
}
