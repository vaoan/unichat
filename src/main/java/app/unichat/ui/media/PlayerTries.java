package app.unichat.ui.media;

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * A video's players: when one fails or ends far too early ({@link MediaPlayers#endsEarly}), it's let go and another is
 * made, up to {@link #TRIES}, before the fallback (a file chip, the failure screen), each failure logged ({@link MediaLog}). JavaFX's player
 * on Windows failed about half the time on the same MP4 that played the next time: a race in it, not the file. The
 * viewer, the chat's videos and the tests all go through {@link #open}: the rule is written once. UI thread.
 *
 * @param <P> the player (JavaFX's {@code MediaPlayer}; a test's fake)
 */
final class PlayerTries<P> {
    /** Players made for one file before giving up: three, as Windows' player at times failed twice running (CI) and then played. */
    static final int TRIES = 3;

    /** How a player is made: it tells {@code failed} when it fails, at once (and gives null) or later. */
    @FunctionalInterface
    interface Opener<P> {
        @Nullable P open(Consumer<String> failed);
    }

    /** How a failed player is let go: {@code gone} runs once it is (disposed), on the UI thread. */
    @FunctionalInterface
    interface LetGo<P> {
        void letGo(P player, Runnable gone);
    }

    /** A player made, for its user to show and play; {@code failed} is how that user says it failed later (it ended early). */
    @FunctionalInterface
    interface Made<P> {
        void made(P player, Consumer<String> failed);
    }

    private final String where;
    private final @Nullable Path file;
    private final String fallback;
    private final long since = System.nanoTime();
    private final List<String> failures = new ArrayList<>();
    /** Which player is the current one: a failure of another, or one said twice, is old news. */
    private int attempt;

    /** @param fallback what's done when the last try fails, for the log */
    PlayerTries(String where, @Nullable Path file, String fallback) {
        this.where = where;
        this.file = file;
        this.fallback = fallback;
    }

    /**
     * A player from {@code opener}, handed to {@code made}. One that fails is handed to {@code letGo} (none, when it failed
     * before it was made) and, once it's gone, another is made while {@link #TRIES} allow; else
     * {@code gaveUp} hears every failure, once. Nothing is made or heard once {@code live} is false (the window closed, the
     * row scrolled away). Windows' player failed at once (ERROR_MEDIA_INVALID) or ended at once, made while the one before
     * it was still being disposed: the next waits for it.
     */
    void open(BooleanSupplier live, Opener<P> opener, Made<P> made, LetGo<P> letGo, Consumer<List<String>> gaveUp) {
        if (!live.getAsBoolean()) return;
        int mine = ++attempt;
        List<P> opened = new ArrayList<>(1); // the player once made, for its failure to let it go
        boolean[] opening = {true}; // a failure while it's being made is dealt with once it's made (or not)
        Consumer<String> failed = why -> {
            if (mine != attempt || !live.getAsBoolean()) return;
            attempt++; // heard once
            failures.add(why);
            MediaLog.failed(where, why, file, since, again() ? "trying a new player" : fallback);
            if (!opening[0]) next(opened, live, opener, made, letGo, gaveUp);
        };
        @Nullable P p = opener.open(failed);
        opening[0] = false;
        if (p != null) opened.add(p);
        if (mine != attempt) next(opened, live, opener, made, letGo, gaveUp); // failed at once
        else if (p == null) failed.accept("no player");
        else made.made(p, failed);
    }

    private boolean again() {
        return failures.size() < TRIES;
    }

    /** After a failure: the failed player, if any, let go and, once it's gone, another made or the fallback. */
    private void next(List<P> failedOne, BooleanSupplier live, Opener<P> opener, Made<P> made,
            LetGo<P> letGo, Consumer<List<String>> gaveUp) {
        boolean again = again();
        Runnable then = () -> {
            if (again) open(live, opener, made, letGo, gaveUp);
            else if (live.getAsBoolean()) gaveUp.accept(List.copyOf(failures));
        };
        if (failedOne.isEmpty()) then.run();
        else letGo.letGo(failedOne.getFirst(), then);
    }
}
