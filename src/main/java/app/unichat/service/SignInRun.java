package app.unichat.service;

import java.nio.file.Path;
import java.util.Map;

/** One way in, run for one window's sign-in: it shows its screens and answers what the person does on them. */
interface SignInRun {
    /** Shows its first screen and starts what it waits for. */
    void begin();

    /** The person pressed {@code id}. */
    default void choose(String id) { /* nothing to choose on this screen */ }

    /** The person sent the fields. */
    default void submit(Map<String, String> values) { /* no fields on this screen */ }

    /** The person picked a cookies.txt. */
    default void useCookieFile(Path file) { /* no file asked for */ }

    /** The window's embedded site gave these. */
    default void captured(Map<String, String> values) { /* no site open */ }

    /** The person left: everything waited for stops, and nothing it hears later is shown. */
    void cancel();
}
