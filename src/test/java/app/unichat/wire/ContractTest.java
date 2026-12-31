package app.unichat.wire;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The contract: generated from the roles, closed and exact about null, kept in sync, and versioned by what breaks. */
class ContractTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    /** A value with a field that may be null and one that may not. */
    record Note(String text, @Nullable String author, Instant at, Duration took, Path file) {}

    /** A family of values. */
    sealed interface Shape permits Round, Square {}

    record Round(int radius) implements Shape {}

    record Square(int side) implements Shape {}

    /** A role of the test's. */
    interface Notes {
        List<Note> notes();

        CompletableFuture<Note> write(String text, Consumer<Double> progress);

        Shape shape();

        void file(String in, boolean delete, String let);
    }

    private static ObjectNode contract() {
        return Contract.of(Map.of("notes", new WireServer.Role(Notes.class, new Object())));
    }

    @Test
    void everyRecordIsClosedAndSaysWhatMayBeNull() {
        JsonNode note = contract().path("$defs").path("ContractTest.Note");
        assertFalse(note.path("additionalProperties").asBoolean(true), "closed: no field outside the contract");
        assertEquals(JSON.createArrayNode().add("string").add("null"), note.path("properties").path("author").path("type"));
        List<String> required = JSON.convertValue(note.path("required"), JSON.getTypeFactory().constructCollectionType(List.class, String.class));
        assertTrue(required.containsAll(List.of("text", "at", "took", "file")), required.toString());
        assertFalse(required.contains("author"));
    }

    @Test
    void aFamilyCarriesItsKind() {
        JsonNode shape = contract().path("$defs").path("ContractTest.Shape");
        assertEquals(2, shape.path("oneOf").size());
        assertEquals("app.unichat.wire.ContractTest$Round",
                contract().path("$defs").path("ContractTest.Round").path("properties").path("@type").path("const").asText());
    }

    @Test
    void datesDurationsAndPathsAreText() {
        JsonNode p = contract().path("$defs").path("ContractTest.Note").path("properties");
        assertEquals("date-time", p.path("at").path("format").asText());
        assertEquals("duration", p.path("took").path("format").asText());
        assertEquals("string", p.path("file").path("type").asText());
        assertTrue(p.path("file").path("x-handle").asBoolean(), "a path is a file handle on the wire");
    }

    @Test
    void aCallbackParameterIsACallbackIdAndItsMethodsAreListed() {
        ObjectNode c = contract();
        JsonNode write = c.path("roles").path("notes").path("write").get(0);
        assertEquals("Consumer", write.path("params").get(1).path("x-role").asText());
        assertTrue(write.path("result").path("x-job").asBoolean(), "a future is a job");
        assertTrue(c.path("handedOut").path("Consumer").has("accept"), "what the callback hears is listed");
    }

    @Test
    void theCommittedContractIsTheCodes() throws Exception {
        Map<String, WireServer.Role> roles = Contract.served();
        String fix = "The roles changed: run ./mvnw -q compile exec:java -Dexec.mainClass=app.unichat.wire.Contract and commit " + Contract.FILE + " and " + Contract.SCRIPT;
        assertEquals(Contract.text(roles), Files.readString(Path.of(Contract.FILE), StandardCharsets.UTF_8), fix);
        assertEquals(Contract.javascript(Contract.of(roles)), Files.readString(Path.of(Contract.SCRIPT), StandardCharsets.UTF_8), fix);
    }

    @Test
    void aBreakingChangeNeedsANewMajor() throws Exception {
        JsonNode before = JSON.readTree("""
                {"roles":{"r":{"m":[{"types":["java.lang.String"],"params":[{"type":"string"}],"result":{"type":"null"}}],
                               "gone":[{"types":[],"params":[],"result":{"type":"null"}}]}},
                 "$defs":{"V":{"type":"object","properties":{"a":{"type":"string"},"b":{"type":"integer"},"c":{"type":["string","null"]}},
                               "required":["a","b"]}}}""");
        JsonNode after = JSON.readTree("""
                {"roles":{"r":{"m":[{"types":["java.lang.String","int"],"params":[{"type":"string"},{"type":"integer"}],"result":{"type":"null"}}],
                               "added":[{"types":[],"params":[],"result":{"type":"null"}}]}},
                 "$defs":{"V":{"type":"object","properties":{"a":{"type":"integer"},"c":{"type":"string"},"d":{"type":["string","null"]}},
                               "required":["a","c"]}}}""");
        List<String> found = Contract.breaking(before, after);
        assertTrue(found.stream().anyMatch(s -> s.startsWith("r.m")), "a parameter added: " + found);
        assertTrue(found.contains("r.gone[] removed or changed"), "a method removed: " + found);
        assertTrue(found.contains("V.b removed"), found.toString());
        assertTrue(found.contains("V.a changed type"), found.toString());
        assertTrue(found.contains("V.c is now required"), found.toString());
        assertTrue(found.stream().noneMatch(s -> s.contains("added") || s.contains("V.d")), "adding never breaks: " + found);
        assertEquals(List.of(), Contract.breaking(before, before));
    }

    /** An addition, nothing broken: the same version would say windows of it know everything there is. */
    @Test
    void anAdditionNeedsANewMinor() throws Exception {
        JsonNode before = JSON.readTree("""
                {"version":"3.1","$defs":{"V":{"type":"object","properties":{"a":{"type":"string"}}}}}""");
        JsonNode after = JSON.readTree("""
                {"version":"3.1","$defs":{"V":{"type":"object","properties":{"a":{"type":"string"},"b":{"type":"string"}}}}}""");
        assertEquals("3.2 or 4.0", versionProblem(before, after), "added: a new minor");
        assertNull(versionProblem(before, ((ObjectNode) after.deepCopy()).put("version", "3.2")));
        assertNull(versionProblem(before, ((ObjectNode) before.deepCopy()).put("version", "3.1")), "nothing changed");
        assertNull(versionProblem(before, ((ObjectNode) after.deepCopy()).put("version", "4.0")));
    }

    /**
     * The committed contract against the last release's (the last commit's where there are no tags, as on CI): breaking
     * changes only with a greater major, additions with a greater minor at least.
     */
    @Test
    void theVersionSaysWhatChangedSinceTheLastRelease() throws Exception {
        String last = git("describe", "--tags", "--abbrev=0", "--match", "v*");
        String was = git("show", (last == null ? "HEAD" : last.strip()) + ":" + Contract.FILE);
        if (was == null) return; // no history: a source archive
        String problem = versionProblem(JSON.readTree(was), JSON.readTree(Files.readString(Path.of(Contract.FILE))));
        assertNull(problem, "Raise Contract.CURRENT to " + problem + " (since " + last + ") and write the contract again");
    }

    /** What the version must be raised to for what changed from {@code was} to {@code now}; null when it says it. */
    private static @Nullable String versionProblem(JsonNode was, JsonNode now) {
        Contract.Version before = Contract.Version.parse(was.path("version").asText());
        Contract.Version after = Contract.Version.parse(now.path("version").asText());
        if (before == null || after == null) return null;
        if (!Contract.breaking(was, now).isEmpty()) return after.major() > before.major() ? null : (before.major() + 1) + ".0";
        boolean changed = !((ObjectNode) was.deepCopy()).without("version").equals(((ObjectNode) now.deepCopy()).without("version"));
        boolean raised = after.major() > before.major() || (after.major() == before.major() && after.minor() > before.minor());
        return !changed || raised ? null : before.major() + "." + (before.minor() + 1) + " or " + (before.major() + 1) + ".0";
    }

    /** What git says, or null when it fails (no repository, no tag). */
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "git with the test's own arguments")
    private static @Nullable String git(String... args) throws java.io.IOException, InterruptedException {
        List<String> command = new java.util.ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process git = new ProcessBuilder(command).redirectErrorStream(true).start(); // lgtm[java/relative-path-command] git from PATH, as the person and CI run it; a test only
        git.getOutputStream().close();
        String said = new String(git.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return git.waitFor() == 0 ? said : null;
    }

    @Test
    void everyRecordHasAnExample() {
        ObjectNode c = contract();
        for (var it = c.path("$defs").fieldNames(); it.hasNext(); ) {
            String name = it.next();
            assertTrue(c.path("examples").has(name), "an example of " + name);
        }
        assertEquals("text", c.path("examples").path("ContractTest.Note").path("text").asText());
        ObjectNode whole = Contract.of(Contract.served());
        for (var it = whole.path("$defs").fieldNames(); it.hasNext(); ) {
            String name = it.next();
            assertEquals(List.of(), ContractCheck.problems(whole.path("examples").path(name), whole.path("$defs").path(name), whole.path("$defs")),
                    "the example of " + name + " is as the contract says");
        }
    }

    @Test
    void aParameterNamedLikeAJavaScriptWordIsRenamedInTheScript() {
        String js = Contract.javascript(contract());
        assertTrue(js.contains("export function notes_file(in_, delete_, let_) { return call('notes', 'file', [in_, delete_, let_]"), js);
    }

    @Test
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "node checks a copy of the repo's own generated file")
    void theCommittedScriptIsJavaScript(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Path node = app.unichat.Present.orSkip(app.unichat.support.BundledTools.onPath("node"), "no node here");
        Path copy = dir.resolve("contract.mjs"); // .mjs: read as a module
        Files.copy(Path.of(Contract.SCRIPT), copy);
        Process p = new ProcessBuilder(node.toString(), "--check", copy.toString()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, p.waitFor(), out);
    }

    /** A role's text constants reach the web as the contract's, and no page keeps a copy of one. */
    @Test
    void theWebNamesTheCoresTextsByTheirConstants() throws Exception {
        JsonNode constants = new ObjectMapper().readTree(Files.readString(Path.of(Contract.FILE))).path("constants");
        assertEquals(app.unichat.api.SignIns.PAGE, constants.path("signIns_PAGE").asText());
        assertEquals(app.unichat.api.SettingsPages.HELD, constants.path("settings_HELD").asText());
        String script = Files.readString(Path.of(Contract.SCRIPT));
        assertTrue(script.contains("export const signIns_PAGE = \"addAccount\";"), "exported for the page");
        Path web = app.unichat.Present.of(Path.of(Contract.SCRIPT).getParent());
        try (var files = Files.walk(web)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".js") && !p.startsWith(web.resolve("vendor"))
                    && !p.equals(Path.of(Contract.SCRIPT))).toList()) {
                String js = Files.readString(f);
                for (Map.Entry<String, JsonNode> c : constants.properties()) {
                    String v = c.getValue().asText();
                    assertFalse(js.contains("'" + v + "'") || js.contains("\"" + v + "\""),
                            f + " copies " + c.getKey() + "'s text: import it from contract.js");
                }
            }
        }
    }
}
