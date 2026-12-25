package app.unichat.service;

import app.unichat.api.SignIns;
import app.unichat.service.pages.Drawn;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** One way in, run for one window's sign-in: it shows its screens and answers what the person does on them. */
interface SignInRun {
    /** Shows its first screen and starts what it waits for. */
    void begin();

    /** The person pressed {@code id}. */
    default void choose(String id) { /* nothing to choose on this screen */ }

    /** The person sent the fields. */
    default void submit(Map<String, String> values) { /* no fields on this screen */ }

    /** The person picked a cookies.txt. */
    default boolean useCookieFile(Path file) { return false; }

    /** The window's embedded site gave these. */
    default void captured(Map<String, String> values) { /* no site open */ }

    /** The person typed {@code value} in a drawn item ({@code SignIns.View.keys}); refused on a screen with none. */
    default void set(String itemId, String value) { throw Drawn.gone(); }

    /** The person pressed a drawn item; refused on a screen with none. */
    default CompletableFuture<String> press(String itemId, String option) { throw Drawn.gone(); }

    /** The person left: everything waited for stops, and nothing it hears later is shown. */
    void cancel();

    /** The choice that closes the core's Chrome: the one pressed while something is on its way. */
    String CANCEL = "cancel";

    /**
     * Whether {@code id} may be pressed now: {@code shown} offers it, enabled, and nothing else is on its way
     * ({@code busy}); {@link #CANCEL}, only while something is.
     */
    static boolean mayPress(String id, SignIns.View shown, boolean busy) {
        return offers(shown, id) && (CANCEL.equals(id) == busy);
    }

    /** Whether {@code shown} offers {@code id}, enabled. */
    static boolean offers(SignIns.View shown, String id) {
        return shown.choices().stream().anyMatch(c -> c.id().equals(id) && c.enabled());
    }
}
