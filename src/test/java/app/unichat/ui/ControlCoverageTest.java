package app.unichat.ui;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Method;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every control of the Java window has a test that presses it as a person does: {@link ControlInventory} lists them from
 * the code, each {@link Covers} names the ones its test presses, and a control nobody covers fails the build. Plain (no
 * JavaFX started): it reads the code and the compiled tests, so CI's every job runs it.
 */
class ControlCoverageTest {
    /** A class's use of a Person in its code: one, a window's (pw.person), or a hand that presses through one. */
    private static final java.util.regex.Pattern PERSON_USED =
            java.util.regex.Pattern.compile("\\bPerson\\b|\\.person\\b|\\b(?:Rows|ComposerHands)\\.\\w+\\(");

    /** Each covering test method and the keys it names, read from the compiled tests. */
    private static Map<Method, List<String>> covering() throws IOException, URISyntaxException, ClassNotFoundException {
        Path root = Path.of(ControlCoverageTest.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Map<Method, List<String>> out = new LinkedHashMap<>();
        List<Path> classes;
        try (Stream<Path> files = Files.walk(root)) {
            classes = files.filter(p -> p.toString().endsWith(".class")).sorted().toList();
        }
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        for (Path c : classes) {
            String rel = root.relativize(c).toString().replace('\\', '/');
            String name = rel.substring(0, rel.length() - ".class".length()).replace('/', '.');
            if (name.endsWith("package-info")) continue;
            Class<?> type = Class.forName(name, false, loader);
            for (Method m : type.getDeclaredMethods()) {
                Covers covers = m.getAnnotation(Covers.class);
                if (covers != null) out.put(m, List.of(covers.value()));
            }
        }
        return out;
    }

    @Test
    void everyControlOfTheWindowHasATestThatPressesItAsAPersonDoes() throws Exception {
        Set<String> covered = new HashSet<>();
        covering().values().forEach(covered::addAll);
        List<String> missing = ControlInventory.all().stream().filter(c -> !covered.contains(c.key()))
                .map(c -> c.key() + "  (" + c.where() + ")").toList();
        assertTrue(missing.isEmpty(), missing.size() + " of " + ControlInventory.all().size() + " controls have no test pressing"
                + " them (a test with @Covers(\"<key>\"), driven by Person):\n  " + String.join("\n  ", missing));
    }

    @Test
    void everyCoveredKeyIsAControlOfTheWindow() throws Exception {
        Set<String> known = ControlInventory.all().stream().map(ControlInventory.Control::key).collect(Collectors.toSet());
        Set<String> stale = new TreeSet<>();
        for (Map.Entry<Method, List<String>> e : covering().entrySet()) {
            for (String k : e.getValue()) if (!known.contains(k)) stale.add(k + "  (" + where(e.getKey()) + ")");
        }
        assertEquals(Set.of(), stale, "keys named by @Covers that are no control (moved, renamed or gone): name the control again");
    }

    /**
     * A cover counts only from a UI test that acts as a person: a {@code @Test} of a {@code *PressUiTest} (the name CI's
     * Windows job runs them by, {@code WorkflowRulesTest}) that uses {@link Person}.
     */
    @Test
    void everyCoverIsAUiTestDrivenByAPerson() throws Exception {
        List<String> wrong = new ArrayList<>();
        for (Method m : covering().keySet()) {
            Class<?> top = m.getDeclaringClass();
            while (top.getEnclosingClass() != null) top = top.getEnclosingClass();
            if (!isTest(m)) wrong.add(where(m) + ": not a test JUnit runs (@Test, or a template such as @GoodClipsPlay)");
            if (!top.getSimpleName().endsWith("PressUiTest")) wrong.add(where(m) + ": not in a *PressUiTest (headless, and on Windows)");
            if (!PERSON_USED.matcher(code(source(top))).find()) wrong.add(where(m) + ": its class never uses Person");
        }
        assertEquals(List.of(), wrong);
    }

    /** The inventory reads what it should: the hover bar's "⋯" (the button that broke for real) is a control of it. */
    @Test
    void theInventoryFindsTheHoverBarsButtons() {
        Set<String> keys = ControlInventory.sites().stream().map(ControlInventory.Control::key).collect(Collectors.toSet());
        assertTrue(keys.containsAll(List.of("timeline/MessageActionsUi.java:hoverActions.more", "timeline/MessageActionsUi.java:hoverActions.message.react")), String.valueOf(keys));
        assertTrue(keys.stream().noneMatch(ControlInventory.NOT_CONTROLS::containsKey), "factories aren't controls");
        assertEquals(keys.size(), ControlInventory.sites().size(), "every key names one control");
    }

    @Test
    void aControlIsNamedByItsTextThenItsNameThenItsHandler() {
        assertEquals("composer.send", ControlInventory.label("Button b = Icons.iconButton(Icons.SEND, I18n.t(\"composer.send\"), this::send);"));
        assertEquals("go", ControlInventory.label("Button go = new Button(sheet.send());"));
        assertEquals("tile.setOnMouseClicked", ControlInventory.label("tile.setOnMouseClicked(e -> {"));
        assertEquals("setOnContextMenuRequested", ControlInventory.label("setOnContextMenuRequested(e -> {"));
    }

    /** A control is keyed under the method it's made in: one added in another method never takes its key (the review). */
    @Test
    void aControlsKeyNamesTheMethodOrConstructorItsMadeIn() {
        List<String> lines = List.of(
                "final class Bar {",
                "    private final Button close = new Button(\"x\");",
                "    Bar(Runnable onClose) {",
                "        Button b = new Button(\"a\");",
                "    }",
                "    private static List<Button> buttons(int n,",
                "            String name) {",
                "        if (n > 0) {",
                "            foo.setOnMouseClicked(e -> { });",
                "    private static final class Tile {",
                "        void draw() {",
                "            Button t = new Button(\"t\");");
        assertEquals("", ControlInventory.member(lines, 1), "a field's own");
        assertEquals("Bar", ControlInventory.member(lines, 3), "the constructor");
        assertEquals("buttons", ControlInventory.member(lines, 8), "a method declared over two lines, through an if");
        assertEquals("draw", ControlInventory.member(lines, 11), "a nested class's method");
    }

    /**
     * A method that makes a control is a factory: each call of it, or the method handed on, is the control, and what it
     * makes inside isn't (the rail's "+" and settings were one key, pressed for neither); an override's control is its
     * own; a class of the window's own named like a control isn't one; a drop, a wheel, a hover and a list's choice are.
     */
    @Test
    void eachCallOfAFactoryIsAControlAndWhatItMakesInsideIsnt() {
        List<String> rail = List.of(
                "import javafx.scene.control.Button;",
                "final class Rail {",
                "    Rail() {",
                "        addAccount = railButton(plus);",
                "        list.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> open(b));",
                "    }",
                "    void draw() {",
                "        top.add(places.computeIfAbsent(id, this::place));",
                "        spin = new Spinner(p);",
                "        target.setOnDragDropped(e -> drop(e));",
                "    }",
                "    private Button place(String id) {",
                "        Button b = railButton(icon(id));",
                "        return b;",
                "    }",
                "    private static Button railButton(Node graphic) {",
                "        Button b = new Button();",
                "        return b;",
                "    }",
                "}");
        List<String> bar = List.of(
                "final class CloakBar extends TaskBar {",
                "    @Override",
                "    protected Button button(TaskAction a) {",
                "        return Icons.iconButton(Icons.CLOSE, a.label(), a.run());",
                "    }",
                "}");
        List<String> icons = List.of(
                "final class Icons {",
                "    public static javafx.scene.control.Button iconButton(String icon, String tooltip, Runnable action) {",
                "        javafx.scene.control.Button b = new javafx.scene.control.Button();",
                "    }",
                "}");
        Map<String, List<String>> sources = Map.of("chats/Rail.java", rail, "timeline/CloakBar.java", bar, "Icons.java", icons);
        List<ControlInventory.Factory> factories = ControlInventory.factories(sources);
        assertEquals(List.of("Rail.addAccount", "Rail.list.getSelectionModel", "draw.place", "draw.target.setOnDragDropped"),
                ControlInventory.sites("chats/Rail.java", rail, factories).stream().map(c -> c.key().substring("chats/Rail.java:".length())).toList());
        assertEquals(List.of("timeline/CloakBar.java:button.iconButton"),
                ControlInventory.sites("timeline/CloakBar.java", bar, factories).stream().map(ControlInventory.Control::key).toList());
        assertEquals(List.of(), ControlInventory.sites("Icons.java", icons, factories), "the factory's own button");
    }

    /** {@code source} without its comments and strings: what it runs, not what it says. */
    static String code(String source) {
        return source.replaceAll("\"(?:\\\\.|[^\"\\\\\\n])*\"", "\"\"").replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
    }

    /** A test JUnit runs: {@code @Test}, or a template ({@code @RepeatedTest}, {@code @GoodClipsPlay}: each is {@code @Testable} through them). */
    static boolean isTest(Method m) {
        return org.junit.platform.commons.support.AnnotationSupport.isAnnotated(m, org.junit.platform.commons.annotation.Testable.class);
    }

    /** A cover on a test run again (a media test under {@code @GoodClipsPlay}) counts as one on a {@code @Test}; a method JUnit never runs doesn't. */
    @Test
    void aTemplateTestCountsAndAPlainMethodDoesnt() throws Exception {
        assertTrue(isTest(ControlCoverageTest.class.getDeclaredMethod("aTemplateTestCountsAndAPlainMethodDoesnt")), "a @Test");
        assertTrue(isTest(Class.forName("app.unichat.ui.media.VideoControlsPressUiTest").getDeclaredMethod("playPauseAndTheTenSecondJumps")), "a @GoodClipsPlay");
        assertTrue(isTest(MediaLoadingUiTest.class.getDeclaredMethod("aStickerSetsTilesShowTheirLoadAndCanTryAgain")), "a @RepeatedTest");
        assertFalse(isTest(ControlCoverageTest.class.getDeclaredMethod("isTest", Method.class)), "a helper");
    }

    @Test
    void aClassOnlyNamingPersonInItsCommentsOrStringsDoesntUseOne() {
        assertFalse(PERSON_USED.matcher(code("/** pressed as a Person does */ class A { String s = \"Person\"; } // Person")).find());
        assertFalse(PERSON_USED.matcher(code("class A { PersonWindow w; }")).find(), "a PersonWindow alone isn't pressing");
        assertTrue(PERSON_USED.matcher(code("class A { void f() { pw.person.press(b); } }")).find());
        assertTrue(PERSON_USED.matcher(code("class A { void f() { Rows.choose(w, m, t); } }")).find());
    }

    /** {@code top}'s source, found among the tests' own files. */
    private static String source(Class<?> top) throws IOException {
        String file = top.getName().replace('.', '/') + ".java";
        try (Stream<Path> files = Files.walk(Path.of("src/test/java"))) {
            Path found = files.filter(p -> p.toString().replace('\\', '/').endsWith(file)).findFirst()
                    .orElseThrow(() -> new AssertionError("no source for " + top.getName()));
            return Files.readString(found, StandardCharsets.UTF_8);
        }
    }

    private static String where(Method m) {
        return m.getDeclaringClass().getName() + "#" + m.getName();
    }
}
