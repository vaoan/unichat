package app.unichat.model;

import org.jspecify.annotations.Nullable;

/** The parts of a Matrix user id ({@code @ana:example.org}): the one place they're read. */
public final class MatrixIds {
    private MatrixIds() {}

    /** Between the "@" and the first colon ({@code ana}); all after the "@" without a colon; "" for null. */
    public static String localpart(@Nullable String userId) {
        if (userId == null) return "";
        int colon = userId.indexOf(':');
        int start = userId.startsWith("@") ? 1 : 0;
        return colon > start ? userId.substring(start, colon) : userId.substring(start);
    }

    /** The server: all after the first colon ({@code example.org}); "" for none. */
    public static String server(@Nullable String userId) {
        if (userId == null) return "";
        int colon = userId.indexOf(':');
        return colon < 0 ? "" : userId.substring(colon + 1);
    }
}
