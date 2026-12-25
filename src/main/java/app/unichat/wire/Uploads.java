package app.unichat.wire;

import app.unichat.support.Folders;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Files a window that isn't on this disk hands the core (a photo to send): each in a folder of its own, under a name
 * cleaned so it can't leave it nor be one Windows keeps, streamed to disk; a day later they go.
 */
final class Uploads {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int LONGEST = 120;
    private static final Duration KEPT = Duration.ofDays(1);
    private static final Set<String> WINDOWS_NAMES = Set.of("con", "prn", "aux", "nul",
            "com1", "com2", "com3", "com4", "com5", "com6", "com7", "com8", "com9",
            "lpt1", "lpt2", "lpt3", "lpt4", "lpt5", "lpt6", "lpt7", "lpt8", "lpt9");

    private final Path folder;

    Uploads(Path folder) {
        this.folder = folder;
    }

    /** {@code length} bytes of {@code in}, kept as {@code name}: where; refused (and nothing left) if fewer arrive. */
    Path store(InputStream in, long length, String name) throws IOException {
        byte[] random = new byte[16];
        RANDOM.nextBytes(random);
        Folders.ownerOnly(folder); // what's uploaded may be private (a cookies.txt): no other account reads it
        Path own = Folders.ownerOnly(folder.resolve(HexFormat.of().formatHex(random)));
        Path file = own.resolve(clean(name));
        boolean whole = false;
        try (OutputStream out = Files.newOutputStream(file)) {
            byte[] buffer = new byte[64 * 1024];
            long left = length;
            while (left > 0) {
                int read = in.read(buffer, 0, (int) Math.min(buffer.length, left));
                if (read < 0) throw new IOException("The upload ended early");
                out.write(buffer, 0, read);
                left -= read;
            }
            whole = true;
        } finally {
            if (!whole) {
                Files.deleteIfExists(file);
                Files.deleteIfExists(own);
            }
        }
        return file;
    }

    /**
     * A name that stays in its folder: the last part of what was given, no control or reserved characters, no leading
     * dot, not one of Windows' device names, at most 120 characters (its extension kept), never empty.
     */
    static String clean(String given) {
        String last = given.substring(Math.max(given.lastIndexOf('/'), given.lastIndexOf('\\')) + 1);
        StringBuilder b = new StringBuilder(last.length());
        last.codePoints().forEach(c -> b.appendCodePoint(c < ' ' || c == 0x7f || "<>:\"|?*".indexOf(c) >= 0 ? '_' : c));
        String name = b.toString().strip();
        while (name.startsWith(".")) name = name.substring(1);
        while (name.endsWith(".")) name = name.substring(0, name.length() - 1);
        name = name.strip();
        if (name.isEmpty()) return "file";
        int dot = name.indexOf('.');
        if (WINDOWS_NAMES.contains(asciiLower(dot < 0 ? name : name.substring(0, dot)))) name = "_" + name;
        if (name.length() > LONGEST) {
            int ext = name.lastIndexOf('.');
            String tail = ext > 0 && name.length() - ext <= 16 ? name.substring(ext) : "";
            name = name.substring(0, LONGEST - tail.length()) + tail;
        }
        return name;
    }

    /** Windows' device names are ASCII: only A to Z fold, so no other letter can turn into one. */
    private static String asciiLower(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'A' && c <= 'Z' ? (char) (c + 'a' - 'A') : c);
        }
        return b.toString();
    }

    /** Uploads kept past a day go (each its folder): when the server starts. */
    static void tidy(Path folder, Clock clock) {
        if (!Files.isDirectory(folder)) return;
        try (Stream<Path> each = Files.list(folder)) {
            for (Path own : each.toList()) {
                if (Files.getLastModifiedTime(own).toInstant().plus(KEPT).isBefore(clock.instant())) delete(own);
            }
        } catch (IOException e) {
            System.err.println("Couldn't tidy the uploads: " + e.getMessage()); // they go next time
        }
    }

    private static void delete(Path own) throws IOException {
        try (Stream<Path> all = Files.walk(own)) {
            for (Path p : all.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(p);
        }
    }
}
