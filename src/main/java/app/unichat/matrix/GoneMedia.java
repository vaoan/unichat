package app.unichat.matrix;

import app.unichat.support.BoundedMap;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Addresses the server or a bridge answered "not there" for (404, 410, {@code M_NOT_FOUND}: an expired avatar), kept a
 * while so they aren't asked again on every redraw or sync. WhatsApp's bridge got the same four expired avatars asked
 * 50-172 times each (2026-12): the window draws the initials meanwhile, as for any failed picture. In memory only, at most
 * {@code max} addresses (the oldest asked goes first), each for {@code keep}.
 */
final class GoneMedia {
    /** WhatsApp's bridge asks the phone for the file again when it answers this: a later ask may get it. */
    static final String RELOAD_NEEDED = "COM.BEEPER.MEDIA_RELOAD_NEEDED";
    static final Duration KEEP = Duration.ofHours(6);
    static final int MAX = 2000;

    private record Answer(MatrixException error, Instant until) { }

    private final Duration keep;
    private final Supplier<Instant> clock;
    private final Map<String, Answer> answers;

    GoneMedia() {
        this(MAX, KEEP, Instant::now);
    }

    GoneMedia(int max, Duration keep, Supplier<Instant> clock) {
        this.keep = keep;
        this.clock = clock;
        this.answers = BoundedMap.byUse(max);
    }

    /** {@code error} was {@code url}'s answer: kept if it says the file is not there and asking again won't change it. */
    synchronized void heard(String url, Throwable error) {
        Throwable e = app.unichat.support.Errors.unwrap(error);
        if (!(e instanceof MatrixException m) || m.status() == 0 || RELOAD_NEEDED.equals(m.errcode())
                || !MediaDownloader.gone(m)) return;
        answers.put(url, new Answer(m, clock.get().plus(keep)));
    }

    /** What {@code url} was answered, while that is kept; null to ask it. */
    synchronized @Nullable MatrixException answer(String url) {
        Answer a = answers.get(url);
        if (a == null) return null;
        if (clock.get().isBefore(a.until())) return new MatrixException(a.error().status(), a.error().errcode(), a.error().getMessage());
        answers.remove(url);
        return null;
    }

    /** How many addresses are kept (for tests). */
    synchronized int size() {
        return answers.size();
    }
}
