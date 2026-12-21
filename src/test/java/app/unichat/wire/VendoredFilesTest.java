package app.unichat.wire;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The web window's third-party modules are exactly the ones pinned in VENDORED.md, and nothing else is there. */
class VendoredFilesTest {
    static final Path DIR = Path.of("src/main/resources/app/unichat/wire/web/vendor");
    private static final Pattern ROW = Pattern.compile("^\\| ([\\w.-]+\\.js) \\|.*\\| ([0-9a-f]{64}) \\|$", Pattern.MULTILINE);

    static Map<String, String> pinned(String table) {
        Map<String, String> out = new TreeMap<>();
        Matcher m = ROW.matcher(table);
        while (m.find()) out.put(m.group(1), m.group(2));
        return out;
    }

    static Map<String, String> present(Path dir) throws IOException, java.security.NoSuchAlgorithmException {
        Map<String, String> out = new TreeMap<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.filter(p -> p.toString().endsWith(".js")).toList()) {
                out.put(f.getFileName().toString(), HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(f))));
            }
        }
        return out;
    }

    @Test
    void eachVendoredFileIsTheOnePinned() throws Exception {
        assertEquals(pinned(table()), present(DIR), "vendor/ must hold exactly the files VENDORED.md pins, byte for byte");
    }

    private static String table() throws IOException { return Files.readString(DIR.resolve("VENDORED.md")); }
}
