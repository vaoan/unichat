package app.unichat.service;

import app.unichat.api.Bars;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The toasts the core says to its windows: to one ({@link #tell}) or to every one listening ({@link #tellAll}), each for
 * the time a toast lasts. A window that starts listening hears the preferences' warning first, if there is one.
 */
public final class Toasts {
    /** How long a toast lasts, and where motion is reduced. */
    static final long MILLIS = 3000;
    static final long REDUCED_MOTION_MILLIS = 5000;
    /** How long a toast that says more than a few words lasts, and where motion is reduced. */
    static final long LONG_MILLIS = 8000;
    static final long LONG_REDUCED_MOTION_MILLIS = 12_000;

    private final Map<String, Consumer<Bars.Toast>> listening = new ConcurrentHashMap<>();
    private final Supplier<@Nullable String> warning;

    /** {@code warning}: what the preferences say about themselves when a window starts listening (null: nothing). */
    Toasts(Supplier<@Nullable String> warning) {
        this.warning = warning;
    }

    /** {@code text} as a toast, for the time every toast lasts. */
    public static Bars.Toast of(String text) {
        return new Bars.Toast(text, MILLIS, REDUCED_MOTION_MILLIS);
    }

    /** {@code text} to {@code window}, if it listens. */
    public void tell(String window, String text) {
        Consumer<Bars.Toast> l = listening.get(window);
        if (l != null) l.accept(of(text));
    }

    /** {@code text}, a sentence or two that needs time to be read, to {@code window}, if it listens. */
    public void tellLong(String window, String text) {
        Consumer<Bars.Toast> l = listening.get(window);
        if (l != null) l.accept(new Bars.Toast(text, LONG_MILLIS, LONG_REDUCED_MOTION_MILLIS));
    }

    /** {@code text} to every window listening. */
    public void tellAll(String text) {
        Bars.Toast t = of(text);
        listening.values().forEach(l -> l.accept(t));
    }

    /** {@code window} hears its toasts with {@code l} from now (the warning first), or none with null. */
    void listen(String window, @Nullable Consumer<Bars.Toast> l) {
        if (l == null) {
            listening.remove(window);
            return;
        }
        listening.put(window, l);
        String said = warning.get();
        if (said != null) l.accept(of(said));
    }
}
