package app.unichat.support;

import org.jspecify.annotations.Nullable;

import java.util.regex.Pattern;

/**
 * The name of a favourite's own copy (the media library's, kept in the data folder and carried to the person's other
 * computers): the favourite's SHA-256 in hex and the file's own short extension. No other name from the account ever
 * becomes a copy's file.
 */
public final class CopyName {
    /** Beside a copy, the hash of what was saved: never a copy itself, though its name has a copy's shape. */
    public static final String SIDECAR = ".sha256";
    private static final Pattern NAME = Pattern.compile("([0-9a-f]{64})(\\.[a-z0-9]{1,8})?");

    private CopyName() {}

    /** Whether {@code name} is a copy's name. */
    public static boolean is(String name) {
        return !name.endsWith(SIDECAR) && NAME.matcher(name).matches();
    }

    /** The favourite's hash {@code name} starts with, or null for a name that isn't a copy's. */
    public static @Nullable String hash(String name) {
        var m = NAME.matcher(name);
        return is(name) && m.matches() ? m.group(1) : null;
    }
}
