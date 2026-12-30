package app.unichat.cloud;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A folder of the vault where each computer keeps one file of its own, {@code <dir>/<machine>.json}, sealed, which only
 * that computer writes ({@link Computers}, {@link Handoffs}): the others' read, only names of ours of a computer still
 * in the vault (a computer slot), and never more than {@link #MAX} of them (more is refused whole: every computer then
 * reads the same, none).
 */
final class OwnFiles {
    static final String JSON_FILE = ".json";
    /** Far more computers than a person has; what's over it is refused, never cut. */
    static final int MAX = 32;
    /** Far more than any file of one computer's: one bigger isn't one. */
    static final int MAX_BYTES = 64 * 1024;

    private OwnFiles() {}

    /** Each of them read: the parsed ones, and the machines whose file didn't open or parse (machine → its slot's label). */
    record Read<T>(List<T> read, Map<String, String> broken) {}

    /** What {@code parse} makes of a machine's file, null when it isn't one. */
    @FunctionalInterface
    interface Parse<T> {
        @Nullable T parse(String machine, String label, byte[] bytes);
    }

    static String path(String dir, String machine) {
        return dir + "/" + machine + JSON_FILE;
    }

    /**
     * The other computers' files under {@code dir} ({@code vault}: the vault's computers, machine → label; {@code mine}:
     * this machine, skipped).
     */
    static <T> Read<T> others(Storage sealed, String dir, Map<String, String> vault, String mine, Parse<T> parse) throws IOException {
        List<String> names = sealed.list(dir);
        if (names.size() > MAX) {
            System.err.println("Cloud: " + names.size() + " files under " + dir + ", more than " + MAX + ": none read");
            return new Read<>(List.of(), Map.of());
        }
        List<T> read = new ArrayList<>();
        Map<String, String> broken = new TreeMap<>();
        for (String name : names) {
            String machine = name.endsWith(JSON_FILE) ? name.substring(0, name.length() - JSON_FILE.length()) : "";
            // Only a name of ours, of a computer still in the vault, becomes a path read.
            if (!Ids.ours(machine) || machine.equals(mine) || !vault.containsKey(machine)) continue;
            T t;
            try {
                byte[] bytes = sealed.get(path(dir, machine));
                t = bytes == null || bytes.length > MAX_BYTES ? null : parse.parse(machine, vault.getOrDefault(machine, ""), bytes);
            } catch (SealedStorage.Damaged e) {
                t = null;
            }
            if (t != null) read.add(t);
            else broken.put(machine, vault.getOrDefault(machine, ""));
        }
        return new Read<>(List.copyOf(read), Map.copyOf(broken));
    }
}
