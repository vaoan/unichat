package app.unichat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Every {@code *UiTest} runs only under a flag a build sets on purpose ({@code -Pheadless-ui} or the person's own),
 * never in a plain {@code verify}: there it would start JavaFX on the real screen, and on CI's Linux, with no display,
 * wait for a toolkit that never starts until GitHub's six-hour limit.
 */
class UiTestsGatedTest {
    private static final Path TESTS = Path.of("src/test/java");
    /** The flags a UI test may run under: the headless profile's two, and the person's own perf and real-input runs. */
    private static final Set<String> FLAGS = Set.of("unichat.uiTests", "unichat.headless", "unichat.perfTests", "unichat.realInputTests");

    @Test
    void everyUiTestRunsOnlyUnderItsFlag() throws IOException {
        List<String> ungated = uiTests().stream().filter(c -> !gated(c)).map(Class::getName).toList();
        assertEquals(List.of(), ungated, "@EnabledIfSystemProperty(named = \"unichat.uiTests\", matches = \"true\") on each");
    }

    @Test
    void aClassWithoutTheFlagIsCaught() {
        assertFalse(gated(UiTestsGatedTest.class));
    }

    private static boolean gated(Class<?> test) {
        EnabledIfSystemProperty flag = test.getAnnotation(EnabledIfSystemProperty.class);
        return flag != null && FLAGS.contains(flag.named()) && "true".equals(flag.matches());
    }

    private static List<Class<?>> uiTests() throws IOException {
        try (Stream<Path> files = Files.walk(TESTS)) {
            List<Class<?>> all = files.filter(f -> f.toString().endsWith("UiTest.java")).map(UiTestsGatedTest::load).toList();
            assertFalse(all.isEmpty(), "the UI tests are found under " + TESTS);
            return all;
        }
    }

    private static Class<?> load(Path source) {
        String name = TESTS.relativize(source).toString().replace(source.getFileSystem().getSeparator(), ".").replaceFirst("\\.java$", "");
        try {
            return Class.forName(name, false, Thread.currentThread().getContextClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(source + " has no class " + name, e);
        }
    }
}
