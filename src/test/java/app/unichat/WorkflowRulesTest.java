package app.unichat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The CI's rules ({@code .github/CLAUDE.md}) hold in every workflow, read as it is: actions pinned by SHA, no
 * expression pasted into a script, the token read-only but where a job publishes, and the two CI-only checks (CodeQL,
 * OWASP Dependency-Check) wired so that a finding fails the run.
 */
class WorkflowRulesTest {
    private static final Path WORKFLOWS = Path.of(".github/workflows");
    private static final Path SUPPRESSIONS = Path.of("dependency-check-suppressions.xml");
    /** CodeQL's suppression queries, run beside security-and-quality so that a suppression in the code counts. */
    private static final String CODEQL_SUPPRESSIONS = ".github/codeql/alert-suppression.qls";
    private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());
    /** A {@code uses:} line: an action at its commit's full SHA, the tag it was in a comment after it. */
    private static final Pattern PINNED = Pattern.compile("\\s*(?:- )?uses: [\\w.-]+/[\\w./-]+@[0-9a-f]{40} # v\\d+(?:\\.\\d+)*");
    private static final Pattern USES_LINE = Pattern.compile("\\s*(?:- )?uses:.*");
    /**
     * The jobs that may write, and what: the ones that publish a release, CodeQL's upload of its results, and the re-run
     * of a build's jobs no runner took.
     */
    private static final Set<String> WRITERS = Set.of("build.yml release contents", "natives.yml publish contents",
            "codeql.yml analyze security-events", "retry-lost-runners.yml retry actions");
    /** The test classes a run names, comma-separated in single quotes. */
    private static final Pattern NAMED_TESTS = Pattern.compile("-Dtest='([^']+)'");
    /** What names the one dependency a suppression is for. */
    private static final Set<String> DEPENDENCY = Set.of("packageUrl", "gav", "sha1", "filePath");

    @Test
    void everyActionIsPinnedByItsCommitsSha() throws IOException {
        for (Path file : workflows()) {
            List<String> lines = Files.readAllLines(file);
            List<String> uses = lines.stream().filter(l -> USES_LINE.matcher(l).matches()).toList();
            for (String line : uses) {
                assertTrue(PINNED.matcher(line).matches(), file + ": \"" + line.strip() + "\" is pinned by its commit's SHA,"
                        + " with the tag in a comment (git ls-remote --tags)");
            }
            assertEquals(values(read(file), "uses").size(), uses.size(), file + ": every uses: is on a line of its own");
        }
    }

    @Test
    void noExpressionIsPastedIntoAScript() throws IOException {
        for (Path file : workflows()) {
            JsonNode workflow = read(file);
            // run: is a shell script, github-script's script: a JavaScript one: both take a value through env: only.
            for (String key : List.of("run", "script")) {
                for (String script : values(workflow, key)) {
                    assertFalse(script.contains("${{"), file + ": a value goes into a " + key + ": through env:, never as ${{ }}: "
                            + script);
                }
            }
        }
    }

    @Test
    void theTokenIsReadOnlyButWhereAJobPublishes() throws IOException {
        for (Path file : workflows()) {
            JsonNode workflow = read(file);
            assertEquals(Map.of("contents", "read"), YAML.convertValue(workflow.path("permissions"), Map.class),
                    file + ": the token reads the contents only, at the top");
            workflow.path("jobs").properties().forEach(job -> {
                JsonNode permissions = job.getValue().path("permissions");
                String name = file.getFileName() + " " + job.getKey();
                // A scalar grants every scope at once: write-all (or anything else) is refused, read-all only reads.
                assertTrue(permissions.isMissingNode() || permissions.isObject() || "read-all".equals(permissions.asText()),
                        name + ": permissions: " + permissions + " (a scope at a time, or read-all)");
                permissions.properties().forEach(p -> {
                    String who = name + " " + p.getKey();
                    assertTrue("read".equals(p.getValue().asText()) || "none".equals(p.getValue().asText()) || WRITERS.contains(who),
                            who + ": " + p.getValue().asText() + " (only " + WRITERS + " write)");
                });
            });
        }
    }

    /** A hung job fails within its own limit, not GitHub's six hours: the tests job ran that long on a UI test that waited for a display. */
    @Test
    void everyJobHasATimeOfItsOwn() throws IOException {
        for (Path file : workflows()) {
            read(file).path("jobs").properties().forEach(job -> {
                JsonNode minutes = job.getValue().path("timeout-minutes");
                assertTrue(minutes.isInt() && minutes.asInt() > 0 && minutes.asInt() <= 180,
                        file.getFileName() + " " + job.getKey() + ": timeout-minutes, a few times its usual length (at most 180)");
            });
        }
    }

    @Test
    void theBuildJobsRunTheWholeVerifyAndNothingTurnsAChecksOff() throws IOException {
        JsonNode jobs = read(WORKFLOWS.resolve("build.yml")).path("jobs");
        assertEquals(List.of("./mvnw -B verify"), mvnw(jobs.path("test")), "the tests job runs the whole verify, as it is");
        assertEquals(List.of("./mvnw -B verify -Pheadless-ui"), mvnw(jobs.path("ui-headless")),
                "the UI job runs verify with the profile, as it is");
        for (Path file : workflows()) {
            for (String name : envNames(read(file))) {
                assertFalse(name.startsWith("MAVEN_"), file + ": " + name + " would add options to every build (MAVEN_ARGS, MAVEN_OPTS)");
            }
        }
    }

    /**
     * The Windows job's tests are named one by one, and a name that matches no class runs nothing there, unseen. The classes
     * a run on the person's Windows PC found failing (2026-12-30: config paths, the fake yt-dlp, owner-only files) are among
     * them: CI had never run them on Windows.
     */
    @Test
    void everyTestTheWindowsJobNamesIsThereAndThoseWindowsBrokeRunThere() throws IOException {
        List<String> named = namedTests("windows");
        for (String broke : List.of("BridgeConfigTest", "HomeserverConfigTest", "LinkSaverTest", "LinkCookiesTest", "LinkVideoTest", "SafeFileTest", "FoldersTest", "UploadsTest", "OwnerAclTest", "WindowsDaclTest", "PowerShellTest", "ServerSecretsTest", "BridgeInstallerTest", "SettingsSplitTest")) {
            assertTrue(named.contains(broke), "windows runs " + broke + ": " + named);
        }
    }

    /**
     * The controls a person presses (every {@code *PressUiTest}, driven by {@code ui/Person}) and the UI tests of menus,
     * popups and media run on Windows too, headless, and a release waits for them: the hover bar's "⋯" passed its tests on
     * Linux and closed at once on Windows (2026-12-31).
     */
    @Test
    void theControlsAPersonPressesAreTestedOnWindowsToo() throws IOException {
        JsonNode jobs = read(WORKFLOWS.resolve("build.yml")).path("jobs");
        JsonNode job = jobs.path("ui-windows");
        assertTrue(job.path("runs-on").asText().startsWith("windows"), "ui-windows runs on Windows: " + job.path("runs-on"));
        List<String> runs = mvnw(job);
        assertFalse(runs.isEmpty(), "ui-windows runs the tests");
        for (String run : runs) assertTrue(run.contains(" test -Pheadless-ui "), "headless, the named tests only (verify's coverage floors are the whole run's): " + run);
        List<String> named = namedTests("ui-windows");
        for (String needed : List.of("*PressUiTest", "PersonUiTest", "WindowsFxThreadUiTest", "HoverBarPopupsUiTest", "MediaViewerUiTest", "VideoUiTest")) {
            assertTrue(named.contains(needed), "ui-windows runs " + needed + ": " + named);
        }
        List<String> needs = new ArrayList<>();
        jobs.path("release").path("needs").forEach(n -> needs.add(n.asText()));
        assertTrue(needs.contains("ui-windows"), "a release waits for it: " + needs);
    }

    /**
     * GitHub cancelled macOS jobs no runner took, 15 minutes after they were queued, and a tag's release waited for a
     * person's "Re-run failed jobs" (2027-01-01/02): every finished build that didn't pass goes through the script that
     * re-runs them (RetryLostRunnersScriptTest), from the default branch's code only.
     */
    @Test
    void aBuildWhoseJobsNoRunnerTookIsReRunByItself() {
        JsonNode retry = read(WORKFLOWS.resolve("retry-lost-runners.yml"));
        String build = read(WORKFLOWS.resolve("build.yml")).path("name").asText();
        JsonNode on = retry.path("on").path("workflow_run");
        assertEquals(List.of(build), textList(on.path("workflows")), "it follows the build workflow: " + retry.path("on"));
        assertEquals(List.of("completed"), textList(on.path("types")), "once a build has finished");
        JsonNode job = retry.path("jobs").path("retry");
        assertEquals(Map.of("contents", "read", "actions", "write", "checks", "read"),
                YAML.convertValue(job.path("permissions"), Map.class), "it re-runs jobs and reads their annotations, nothing more");
        assertTrue(job.path("if").asText().contains("github.event.workflow_run.conclusion != 'success'"), "only a build that didn't pass");
        assertTrue(job.path("if").asText().contains("github.event.workflow_run.path == '.github/workflows/build.yml'"),
                "the build by its file: any workflow can call itself " + build);
        assertTrue(job.path("if").asText().contains("github.event.workflow_run.head_repository.full_name == github.repository"),
                "not a fork's run: its PR can change build.yml");
        // The script dispatches its next look with these, and hands a wait on before the job's own limit kills it.
        assertEquals(List.of("after", "run_id", "waits"), retry.path("on").path("workflow_dispatch").path("inputs").properties().stream()
                .map(Map.Entry::getKey).sorted().toList(), "the inputs the script's next look is dispatched with");
        Matcher wait = Pattern.compile("RETRY_WAIT_SECONDS:-(\\d+)").matcher(readText(Path.of(".github/scripts/retry-lost-runners.sh")));
        assertTrue(wait.find(), "the script's wait has a default");
        int waitSeconds;
        try {
            waitSeconds = Integer.parseInt(wait.group(1));
        } catch (NumberFormatException e) {
            throw new AssertionError("the script's wait isn't a number of seconds: " + wait.group(1), e);
        }
        assertTrue(waitSeconds < job.path("timeout-minutes").asInt() * 60, "a wait ends before the job's limit");
        List<JsonNode> steps = steps(retry, "retry");
        JsonNode checkout = step(steps, "actions/checkout@");
        assertTrue(checkout.path("with").path("ref").isMissingNode(), "the workflow's own ref (the default branch's), never a PR's head");
        assertEquals("false", checkout.path("with").path("persist-credentials").asText(), "no token left in the checkout");
        assertTrue(steps.stream().anyMatch(s -> s.path("run").asText().startsWith(".github/scripts/retry-lost-runners.sh ")),
                "it runs the script: " + steps);
    }

    private static List<String> textList(JsonNode array) {
        List<String> out = new ArrayList<>();
        array.forEach(n -> out.add(n.asText()));
        return out;
    }

    @Test
    void thePatchesGoTestsRunInAJobOfTheirOwnBeforeAnyBuild() {
        JsonNode jobs = read(WORKFLOWS.resolve("natives.yml")).path("jobs");
        JsonNode tests = jobs.path("patch-tests");
        List<String> names = stepNames(tests);
        int applied = names.indexOf("Patches");
        int tagged = names.indexOf("Package and tags");
        int tested = names.indexOf("Test the patches");
        assertTrue(applied >= 0 && applied < tagged && tagged < tested,
                "natives.yml patch-tests: applied, then the build's package and tags, then the tests: " + names);
        assertTrue(tests.path("steps").get(tested).path("run").asText().contains("patched-bridge.sh test"), "it runs them");
        // Third-party tests run there: nothing of theirs may reach what is built and published.
        assertEquals(Map.of(), YAML.convertValue(tests.path("permissions"), Map.class), "patch-tests: no token scope at all");
        assertEquals(List.of("false"), tests.findValuesAsText("cache"), "patch-tests: no Go cache shared with the build");
        assertFalse(tests.toString().contains("upload-artifact"), "patch-tests: nothing uploaded");
        List<String> needs = new ArrayList<>();
        jobs.path("bridges").path("needs").forEach(n -> needs.add(n.asText()));
        assertTrue(needs.contains("patch-tests"), "the bridges are built only once their patches' tests pass: " + needs);
        assertFalse(stepNames(jobs.path("bridges")).contains("Test the patches"), "and never in the job that builds them");
        // What runs there could still save a Go cache (the runner's cache token) under the key the build would restore.
        assertEquals(List.of("false"), jobs.path("bridges").findValuesAsText("cache"), "bridges: no Go cache either");
        assertTrue(tests.path("strategy").path("matrix").path("build").asText().contains("outputs.patched"),
                "patch-tests: only the builds with patches");
        assertTrue(jobs.path("bridges").path("if").asText().contains("!failure()"),
                "bridges: built when patch-tests was skipped (nothing patched), never when it failed");
    }

    /** native/patches/mautrix-go: on the module each bridge builds with, tested before any build, built with them. */
    @Test
    void mautrixGosPatchesAreTestedAndBuiltLikeABridgesOwn() {
        JsonNode jobs = read(WORKFLOWS.resolve("natives.yml")).path("jobs");
        List<String> tests = stepNames(jobs.path("patch-tests"));
        int tagged = tests.indexOf("Package and tags");
        int patched = tests.indexOf("mautrix-go patches");
        int tested = tests.indexOf("Test the mautrix-go patches");
        assertTrue(tagged >= 0 && tagged < patched && patched < tested, "patch-tests: " + tests);
        assertTrue(runOf(jobs.path("patch-tests"), tested).contains("patched-bridge.sh module-test"), "it runs them");
        List<String> builds = stepNames(jobs.path("bridges"));
        int applied = builds.indexOf("mautrix-go patches");
        assertTrue(applied > builds.indexOf("Package and tags") && applied < builds.indexOf("Build"), "bridges: " + builds);
        assertTrue(runOf(jobs.path("bridges"), applied).contains("patched-bridge.sh module "), "applied there");
        assertFalse(builds.contains("Test the mautrix-go patches"), "and never tested in the job that builds them");
        String plan = runOf(jobs.path("plan"), 1);
        assertTrue(plan.contains("b[\"patches\"] or b[\"go_patches\"]"), "patch-tests: also the builds with only mautrix-go's");
    }

    private static String runOf(JsonNode job, int step) {
        return job.path("steps").get(step).path("run").asText();
    }

    /**
     * The Rust workspace ({@code rust/}) is checked on every system Unichat runs on: formatted, clippy with every warning
     * an error, and its tests. Cargo runs third-party build scripts, so the job holds no token scope and its checkout
     * keeps no credentials.
     */
    @Test
    void theRustWorkspaceIsCheckedOnEverySystemWithNoTokenScope() {
        JsonNode rust = read(WORKFLOWS.resolve("build.yml")).path("jobs").path("rust");
        assertEquals(Map.of(), YAML.convertValue(rust.path("permissions"), Map.class), "rust: no token scope at all");
        List<String> systems = new ArrayList<>();
        rust.path("strategy").path("matrix").path("os").forEach(o -> systems.add(o.asText()));
        assertEquals(List.of("ubuntu-latest", "macos-latest", "windows-latest"), systems);
        assertEquals("rust", rust.path("defaults").path("run").path("working-directory").asText(), "it runs in rust/");
        List<String> runs = new ArrayList<>();
        rust.path("steps").forEach(step -> runs.add(step.path("run").asText()));
        for (String wanted : List.of("cargo fmt --check", "cargo clippy --all-targets --locked -- -D warnings",
                "cargo test --locked")) {
            assertTrue(runs.contains(wanted), "rust runs " + wanted + ": " + runs);
        }
        assertEquals(List.of("false"), rust.findValuesAsText("persist-credentials"), "rust: the checkout keeps no token");
    }

    /** Windows runs the cloud between two computers from PowerShell 7 with the UI profile, as the person's PC does. */
    @Test
    void windowsRunsTheCloudTestsAsThePersonsPcDoes() {
        boolean found = false;
        for (JsonNode step : read(WORKFLOWS.resolve("build.yml")).path("jobs").path("windows").path("steps")) {
            String run = step.path("run").asText();
            found |= step.path("shell").asText().equals("pwsh") && run.contains("-Pheadless-ui")
                    && run.contains("BridgedAndLeftAcrossComputersTest") && run.contains("KeptAcrossComputersTest");
        }
        assertTrue(found, "a pwsh step with -Pheadless-ui runs BridgedAndLeftAcrossComputersTest and KeptAcrossComputersTest");
    }

    /** The jobs that run the repo's tests keep no token in their checkout's {@code .git/config} while that code runs. */
    @Test
    void theJobsThatRunTheTestsKeepNoTokenInTheirCheckout() {
        JsonNode jobs = read(WORKFLOWS.resolve("build.yml")).path("jobs");
        for (String job : List.of("test", "ui-headless", "windows", "macos")) {
            assertEquals(List.of("false"), jobs.path(job).findValuesAsText("persist-credentials"), job + ": the checkout keeps no token");
        }
    }

    /**
     * tuwunel is built from the commit versions.env pins (a tag moved upstream fails the plan), with no Rust cache (code
     * of the bridges' jobs, running beside it, could save one under its key), with only the features Unichat uses on
     * both platforms, and what the jobs uploaded reaches the release only through the collector, never merged.
     */
    @Test
    void theHomeserverIsBuiltFromItsPinnedCommitAndOnlyWhatEachJobBuiltIsPublished() throws IOException {
        String versions = Files.readString(Path.of("src/main/resources/app/unichat/server/versions.env"));
        assertTrue(Pattern.compile("(?m)^TUWUNEL_COMMIT=[0-9a-f]{40}$").matcher(versions).find(), "versions.env pins tuwunel's commit");
        JsonNode jobs = read(WORKFLOWS.resolve("natives.yml")).path("jobs");
        assertTrue(jobs.path("plan").toString().contains("TUWUNEL_COMMIT"), "the plan checks the tag against it");
        JsonNode tuwunel = jobs.path("tuwunel");
        assertEquals(List.of("${{ needs.plan.outputs.tuwunel_commit }}"), tuwunel.findValuesAsText("ref"), "checked out by commit");
        assertFalse(tuwunel.toString().contains("rust-cache"), "no Rust cache");
        tuwunel.path("strategy").path("matrix").path("include").forEach(b ->
                assertTrue(b.path("features").asText().startsWith("--no-default-features --features "), b.toString()));
        String file = Files.readString(WORKFLOWS.resolve("natives.yml"));
        assertFalse(file.contains("merge-multiple"), "artifacts are never merged");
        for (String job : List.of("smoke-windows", "publish")) {
            assertTrue(values(jobs.path(job), "run").stream().anyMatch(r -> r.contains("collect-natives.sh\" downloaded out")), job);
        }
    }

    private static List<String> stepNames(JsonNode job) {
        List<String> names = new ArrayList<>();
        job.path("steps").forEach(s -> names.add(s.path("name").asText("")));
        return names;
    }

    @Test
    void aMavenVariableInAnyEnvIsCaught() {
        assertEquals(List.of("MAVEN_ARGS"), envNames(yamlTree("jobs: {a: {env: {MAVEN_ARGS: -Dpmd.skip}, steps: [{run: x}]}}")));
        assertEquals(List.of("MAVEN_OPTS"), envNames(yamlTree("jobs: {a: {steps: [{run: x, env: {MAVEN_OPTS: y}}]}}")));
        assertEquals(List.of("MAVEN_OPTS"), envNames(yamlTree("env: {MAVEN_OPTS: y}\njobs: {}")));
    }

    private static JsonNode yamlTree(String yaml) {
        try {
            return YAML.readTree(yaml);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * The test classes {@code job} of build.yml runs, each name checked: a run names them as {@code -Dtest='A,B*'}, never
     * lets one that matches nothing pass, and each matches a test class (a name that matches none runs nothing, unseen).
     */
    private static List<String> namedTests(String job) throws IOException {
        Set<String> classes;
        try (Stream<Path> files = Files.walk(Path.of("src/test/java"))) {
            classes = files.map(f -> String.valueOf(f.getFileName())).filter(n -> n.endsWith("Test.java"))
                    .map(n -> n.substring(0, n.length() - ".java".length())).collect(Collectors.toSet());
        }
        List<String> named = new ArrayList<>();
        for (String run : mvnw(read(WORKFLOWS.resolve("build.yml")).path("jobs").path(job))) {
            Matcher m = NAMED_TESTS.matcher(run);
            boolean names = m.find();
            assertTrue(names || !run.contains("-Dtest"), "its tests named as -Dtest='A,B*', which this reads: " + run);
            if (names) named.addAll(List.of(m.group(1).split(",")));
            assertFalse(run.contains("failIfNoSpecifiedTests=false"), "a run that matches nothing fails: " + run);
        }
        for (String name : named) {
            Pattern glob = Pattern.compile(Pattern.quote(name).replace("*", "\\E.*\\Q"));
            assertTrue(classes.stream().anyMatch(c -> glob.matcher(c).matches()), job + ": -Dtest names " + name + ", no such test class");
        }
        return named;
    }

    /** The {@code run:} lines of a job that start a build ({@code ./mvnw}). */
    private static List<String> mvnw(JsonNode job) {
        return values(job, "run").stream().filter(r -> r.contains("mvnw")).map(String::strip).toList();
    }

    /** The names of every variable an {@code env:} sets, at the top of a workflow, in a job or in a step. */
    private static List<String> envNames(JsonNode node) {
        List<String> names = new ArrayList<>();
        if (node.isObject()) {
            node.properties().forEach(p -> {
                if (p.getKey().equals("env") && p.getValue().isObject()) p.getValue().properties().forEach(e -> names.add(e.getKey()));
                names.addAll(envNames(p.getValue()));
            });
        } else if (node.isArray()) {
            node.forEach(n -> names.addAll(envNames(n)));
        }
        return names;
    }

    @Test
    void codeqlRunsSecurityAndQualityAndFailsOnAResult() {
        JsonNode workflow = read(WORKFLOWS.resolve("codeql.yml"));
        assertTrue(workflow.path("on").has("push") && workflow.path("on").has("pull_request"), "on push and on pull requests");
        List<JsonNode> steps = steps(workflow, "analyze");
        JsonNode init = step(steps, "github/codeql-action/init@");
        assertEquals("java-kotlin", init.path("with").path("languages").asText());
        assertEquals(List.of("security-and-quality", "./" + CODEQL_SUPPRESSIONS),
                List.of(init.path("with").path("queries").asText().split(",")),
                "security-and-quality, and the suppression queries beside it (nothing else, nothing in their place)");
        assertFalse(init.path("with").has("config"), "a rule left out goes in a config file, where each says why");
        assertEquals(yamlTree("""
                - query: AlertSuppression.ql
                  from: codeql/java-queries
                - query: AlertSuppressionAnnotations.ql
                  from: codeql/java-queries
                """), read(Path.of(CODEQL_SUPPRESSIONS)), "exactly CodeQL's own two suppression queries");
        String config = init.path("with").path("config-file").asText("");
        if (!config.isEmpty()) {
            assertEquals(List.of(), leftOutWithoutReason(readText(Path.of(config.replaceFirst("^\\./", "")))), config);
        }
        JsonNode analyze = step(steps, "github/codeql-action/analyze@");
        assertEquals("sarif", analyze.path("with").path("output").asText(), "the results are written where the next step reads them");
        String gate = steps.get(steps.indexOf(analyze) + 1).path("run").asText();
        assertTrue(gate.contains("sarif/*.sarif") && gate.contains("exit 1"), "the step after the analysis fails on a result: " + gate);
        assertTrue(gate.contains("suppressions"), "a result suppressed in the code with its reason doesn't count: " + gate);
        assertEquals(List.of(), errorsLetThrough(workflow.path("jobs").path("analyze")), "a failing analysis fails the run");
    }

    @Test
    void aCodeqlRuleLeftOutSaysWhyAndIsOneRule() {
        String good = "query-filters:\n  # noise here: why\n  - exclude:\n      id: java/a-rule\n";
        assertEquals(List.of(), leftOutWithoutReason(good));
        assertEquals(List.of(), leftOutWithoutReason("name: x\n" + good + "  # and why\n  - exclude:\n      id: java/b\n"));
        assertEquals(1, leftOutWithoutReason(good.replace("  # noise here: why\n", "")).size(), "no reason");
        assertEquals(1, leftOutWithoutReason(good.replace("# noise here: why", "#")).size(), "an empty reason");
        assertEquals(1, leftOutWithoutReason(good.replace("id: java/a-rule", "id: /java/.*/")).size(), "a pattern");
        assertEquals(1, leftOutWithoutReason(good.replace("id: java/a-rule", "tags: security")).size(), "a whole tag");
        assertEquals(1, leftOutWithoutReason(good.replace("      id: java/a-rule\n", "      id: java/a-rule\n      precision: high\n"))
                .size(), "more than the rule");
        assertEquals(1, leftOutWithoutReason(good.replace("- exclude:", "- include:")).size(), "only exclusions");
        assertEquals(1, leftOutWithoutReason(good + "paths-ignore:\n  - src/test\n").size(), "whole files");
        assertEquals(1, leftOutWithoutReason(good + "disable-default-queries: true\n").size(), "the queries themselves");
    }

    /**
     * What's wrong with a CodeQL config file: it only leaves rules out ({@code query-filters} and a {@code name}), each
     * an {@code exclude} of one rule by its {@code id}, with a comment saying why on the line before it.
     */
    private static List<String> leftOutWithoutReason(String yaml) {
        List<String> problems = new ArrayList<>();
        JsonNode tree = yamlTree(yaml);
        tree.properties().forEach(p -> {
            if (!Set.of("name", "query-filters").contains(p.getKey())) problems.add(p.getKey() + ": a config file only leaves rules out");
        });
        JsonNode filters = tree.path("query-filters");
        filters.forEach(f -> {
            JsonNode exclude = f.path("exclude");
            boolean oneRule = f.size() == 1 && exclude.size() == 1 && exclude.path("id").isTextual()
                    && exclude.path("id").asText().matches("java/[\\w-]+");
            if (!oneRule) problems.add(f + ": an exclude of one rule by its id");
        });
        String[] lines = yaml.split("\n", -1);
        int written = 0;
        for (int i = 0; i < lines.length; i++) {
            if (!lines[i].matches("\\s*-\\s*(exclude|include):.*")) continue;
            written++;
            int before = i - 1;
            while (before >= 0 && lines[before].isBlank()) before--;
            if (before < 0 || !lines[before].matches("\\s*#\\s*\\S.*")) {
                problems.add(lines[i].strip() + ": its reason in a comment on the line before");
            }
        }
        if (written != filters.size()) problems.add("each filter written as \"- exclude:\" on its own line, its reason above it");
        return problems;
    }

    @Test
    void dependencyCheckFailsOnACvssOfSevenWithTheSuppressionsFile() throws IOException {
        JsonNode workflow = read(WORKFLOWS.resolve("build.yml"));
        List<JsonNode> steps = steps(workflow, "dependency-check");
        String check = steps.stream().map(s -> s.path("run").asText()).filter(r -> r.contains("dependency-check-maven"))
                .findFirst().orElseThrow(() -> new AssertionError("a step runs Dependency-Check"));
        List<String> args = List.of(check.split("\\s+"));
        assertTrue(args.stream().anyMatch(a -> a.matches("org\\.owasp:dependency-check-maven:\\d+\\.\\d+\\.\\d+:check")),
                "the plugin at a pinned version: " + check);
        assertEquals(List.of("-DfailBuildOnCVSS=7"), args.stream().filter(a -> a.contains("failBuildOnCVSS")).toList(),
                "a CVSS of 7 or more fails the job, set once: " + check);
        assertTrue(args.contains("-DsuppressionFile=" + SUPPRESSIONS), "the suppressions file, and no other: " + check);
        assertTrue(args.contains("-DdataDirectory=\"$HOME/.dependency-check\""), "its database where the cache keeps it: " + check);
        assertFalse(check.contains("failOnError") || check.contains("skip") || check.contains("failBuildOnAnyVulnerability"),
                "nothing that lets an error or a finding pass: " + check);
        JsonNode restore = step(steps, "actions/cache/restore@");
        JsonNode save = step(steps, "actions/cache/save@");
        assertEquals("~/.dependency-check", restore.path("with").path("path").asText(), "the database is cached between runs");
        assertEquals("~/.dependency-check", save.path("with").path("path").asText(), "the database is cached between runs");
        assertTrue(save.path("if").asText().startsWith("always()"), "what the scan downloaded is kept when it fails: " + save);
        assertEquals(List.of(), errorsLetThrough(workflow.path("jobs").path("dependency-check")), "a failing scan fails the run");
        List<String> needs = new ArrayList<>();
        workflow.path("jobs").path("release").path("needs").forEach(n -> needs.add(n.asText()));
        assertTrue(needs.contains("dependency-check"), "a release waits for it: " + needs);
        assertFalse(Files.readString(Path.of("pom.xml")).contains("dependency-check-maven"),
                "CI only: never in the local verify (its NVD database is ~2 GB)");
    }

    @Test
    void everySuppressionNamesOneDependencyAndOneCveWithItsReason() {
        assertEquals(List.of(), problems(xml(SUPPRESSIONS)), SUPPRESSIONS.toString());
    }

    @Test
    void aSuppressionThatSaysNothingOrReachesTooFarIsCaught() {
        String good = "<suppress><notes>Only the server's jar, never shipped</notes><packageUrl>pkg:maven/a/b@1</packageUrl>"
                + "<cve>CVE-2026-1</cve></suppress>";
        assertEquals(List.of(), problems(parse(good)));
        assertEquals(1, problems(parse(good.replace("Only the server's jar, never shipped", " "))).size(), "no reason");
        assertEquals(1, problems(parse(good.replace("<cve>CVE-2026-1</cve>", "<cvssBelow>7</cvssBelow>"))).size(), "no CVE");
        assertEquals(1, problems(parse(good.replace("<cve>", "<cpe>cpe:/a:x</cpe><cve>"))).size(), "a whole product");
        assertEquals(1, problems(parse(good.replace("<packageUrl>pkg:maven/a/b@1</packageUrl>", ""))).size(), "every dependency");
        assertEquals(1, problems(parse(good.replace("<packageUrl>pkg:maven/a/b@1", "<packageUrl regex=\"true\">.*"))).size(),
                "a pattern");
    }

    /** What's wrong with each {@code <suppress>}: it names one dependency and one CVE, and says why. */
    private static List<String> problems(Document suppressions) {
        List<String> problems = new ArrayList<>();
        for (Element suppress : children(suppressions.getDocumentElement())) {
            Map<String, Integer> names = new TreeMap<>();
            children(suppress).forEach(e -> names.merge(e.getLocalName(), 1, Integer::sum));
            String notes = children(suppress).stream().filter(e -> "notes".equals(e.getLocalName()))
                    .map(Node::getTextContent).findFirst().orElse("");
            Set<String> others = new TreeSet<>(names.keySet());
            others.removeAll(Set.of("notes", "cve"));
            others.removeAll(DEPENDENCY);
            // A regex (<packageUrl regex="true">.*</packageUrl>) names any number of dependencies.
            children(suppress).stream().filter(e -> e.hasAttribute("regex")).forEach(e -> others.add(e.getLocalName() + " regex"));
            boolean oneDependency = names.keySet().stream().filter(DEPENDENCY::contains).mapToInt(names::get).sum() == 1;
            if (notes.isBlank() || names.getOrDefault("cve", 0) != 1 || !oneDependency || !others.isEmpty()) {
                problems.add(names + " notes \"" + notes.strip() + "\": one dependency, one <cve> and its <notes>");
            }
        }
        return problems;
    }

    /** Where a job or one of its steps carries on after an error ({@code continue-on-error} that isn't false). */
    private static List<String> errorsLetThrough(JsonNode job) {
        List<String> found = new ArrayList<>();
        List<JsonNode> places = new ArrayList<>(List.of(job));
        job.path("steps").forEach(places::add);
        for (JsonNode place : places) {
            JsonNode carryOn = place.path("continue-on-error");
            if (!carryOn.isMissingNode() && !"false".equals(carryOn.asText())) {
                found.add(place.path("uses").asText(place.path("run").asText("the job")));
            }
        }
        return found;
    }

    private static List<Path> workflows() throws IOException {
        try (Stream<Path> files = Files.list(WORKFLOWS)) {
            List<Path> all = files.filter(f -> f.toString().endsWith(".yml")).sorted().toList();
            assertTrue(all.contains(WORKFLOWS.resolve("codeql.yml")) && all.contains(WORKFLOWS.resolve("build.yml")), all::toString);
            return all;
        }
    }

    private static String readText(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new IllegalStateException(file + " can't be read", e);
        }
    }

    private static JsonNode read(Path file) {
        try {
            return YAML.readTree(file.toFile());
        } catch (IOException e) {
            throw new IllegalStateException(file + " can't be read", e);
        }
    }

    /** Every text under a key of this name, anywhere in the tree. */
    private static List<String> values(JsonNode node, String key) {
        List<String> found = new ArrayList<>();
        if (node.isObject()) {
            node.properties().forEach(p -> {
                if (p.getKey().equals(key) && p.getValue().isTextual()) found.add(p.getValue().asText());
                found.addAll(values(p.getValue(), key));
            });
        } else if (node.isArray()) {
            node.forEach(n -> found.addAll(values(n, key)));
        }
        return found;
    }

    private static List<JsonNode> steps(JsonNode workflow, String job) {
        List<JsonNode> steps = new ArrayList<>();
        workflow.path("jobs").path(job).path("steps").forEach(steps::add);
        assertFalse(steps.isEmpty(), "a job " + job + " with its steps");
        return steps;
    }

    private static JsonNode step(List<JsonNode> steps, String uses) {
        return steps.stream().filter(s -> s.path("uses").asText().startsWith(uses)).findFirst()
                .orElseThrow(() -> new AssertionError("a step uses " + uses));
    }

    private static List<Element> children(Element parent) {
        List<Element> children = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e) children.add(e);
        }
        return children;
    }

    private static Document xml(Path file) {
        try {
            return parse(Files.readString(file));
        } catch (IOException e) {
            throw new IllegalStateException(file + " can't be read", e);
        }
    }

    private static Document parse(String text) {
        String xml = text.startsWith("<?xml") ? text : "<suppressions xmlns=\"x\">" + text + "</suppressions>";
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            return f.newDocumentBuilder().parse(new InputSource(Reader.of(xml)));
        } catch (Exception e) {
            throw new IllegalStateException("the suppressions can't be read", e);
        }
    }
}
