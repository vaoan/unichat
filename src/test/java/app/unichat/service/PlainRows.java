package app.unichat.service;

import java.time.Instant;
import java.time.ZoneId;

/** What a chat of two's rows are drawn in, with no reply answering anything not loaded (tests). */
public final class PlainRows {
    private PlainRows() {}

    public static ThreadRows.Around around(ZoneId zone, Instant now) {
        return new ThreadRows.Around(false, id -> ThreadRows.Far.NOT_LOADED, zone, now);
    }
}
