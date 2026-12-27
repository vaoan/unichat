package app.unichat.service.picks;

import app.unichat.model.MediaLibrary;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * One media library per file in this program: every window and the core's picks read and change the same one, so a
 * favourite added in one window shows in the others and two copies never write the file over each other.
 */
public final class Libraries {
    private static final Map<Path, MediaLibrary> BY_FILE = new HashMap<>();

    private Libraries() {}

    /** The library kept in {@code file}, made the first time it's asked. */
    public static synchronized MediaLibrary at(Path file) {
        return BY_FILE.computeIfAbsent(file.toAbsolutePath().normalize(), MediaLibrary::new);
    }

    /** The files emptied from outside (a test's data folder): the next to ask reads each again. */
    public static synchronized void forget() {
        BY_FILE.clear();
    }
}
