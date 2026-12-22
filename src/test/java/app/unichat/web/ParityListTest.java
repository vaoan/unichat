package app.unichat.web;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@code docs/WEB-PARITY.md} says, for everything a person can do in the Java window (the inventory's Part 1), which
 * test shows the web window doing it, or in which phase it comes: a row per feature, and every test it names real.
 */
class ParityListTest {
    static final Path LIST = Path.of("docs/WEB-PARITY.md");
    static final Path INVENTORY = Path.of("docs/superpowers/specs/2026-12-21-web-window-inventory.md");
    private static final Path TESTS = Path.of("target/test-classes");

    /** A row: area, feature, the tests that show it ("—" for none yet), its phase. */
    record Row(String area, String feature, List<String> tests, String phase) {}

    static List<Row> rows() throws IOException {
        List<Row> out = new ArrayList<>();
        for (String line : Files.readAllLines(LIST, StandardCharsets.UTF_8)) {
            if (!line.startsWith("| ") || line.startsWith("| Area") || line.startsWith("|---")) continue;
            String[] cells = line.substring(2, line.length() - 2).split(" \\| ", -1);
            List<String> tests = "—".equals(cells[2].strip()) ? List.of()
                    : Stream.of(cells[2].split(",")).map(t -> t.strip().replace("`", "")).toList();
            out.add(new Row(cells[0].strip(), cells[1].strip(), tests, cells[3].strip()));
        }
        return out;
    }

    /** Part 1's features: each top-level bullet's first line, under its area (the section's title before its sources). */
    static List<String> inventory() throws IOException {
        List<String> out = new ArrayList<>();
        String area = "";
        boolean part1 = false;
        for (String line : Files.readAllLines(INVENTORY, StandardCharsets.UTF_8)) {
            if (line.startsWith("## ")) part1 = line.startsWith("## Part 1");
            else if (part1 && line.startsWith("### ")) area = line.substring(4).replaceAll("\\s*\\(.*$", "").strip();
            else if (part1 && line.startsWith("- ")) out.add(area + " / " + line.substring(2).strip().replace("|", "\\|"));
        }
        return out;
    }

    @Test
    void theListCoversTheInventory() throws IOException {
        List<String> listed = rows().stream().map(r -> r.area() + " / " + r.feature()).toList();
        List<String> missing = inventory().stream().filter(f -> !listed.contains(f)).toList();
        assertEquals(List.of(), missing, "a feature of the inventory without its row in " + LIST);
        List<String> phases = List.of("1", "1b", "2", "3", "4", "5", "6", "7", "8", "9");
        assertEquals(List.of(), rows().stream().filter(r -> !phases.contains(r.phase())).toList(), "each row in a phase");
    }

    @Test
    void everyTestTheListNamesExists() throws IOException {
        Map<String, Path> classes;
        try (Stream<Path> all = Files.walk(TESTS)) {
            classes = all.filter(p -> p.toString().endsWith("Test.class")).collect(Collectors.toMap(
                    p -> String.valueOf(p.getFileName()).replace(".class", ""), p -> p, (a, b) -> a));
        }
        List<String> unknown = new ArrayList<>();
        for (Row r : rows()) {
            for (String t : r.tests()) {
                String[] parts = t.split("\\.", 2);
                Path file = parts.length == 2 ? classes.get(parts[0]) : null;
                if (file == null || !hasMethod(file, parts[1])) unknown.add(t);
            }
        }
        assertEquals(List.of(), unknown, "every test named in " + LIST + " is a test method that exists");
    }

    private static boolean hasMethod(Path classFile, String method) {
        String name = TESTS.relativize(classFile).toString().replace(java.io.File.separatorChar, '.').replace(".class", "");
        try {
            for (Method m : Class.forName(name).getDeclaredMethods()) {
                if (m.getName().equals(method) && m.isAnnotationPresent(Test.class)) return true;
            }
            return false;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }
}
