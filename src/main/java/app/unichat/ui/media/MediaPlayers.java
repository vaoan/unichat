package app.unichat.ui.media;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.scene.media.Media;
import javafx.scene.media.MediaException;
import javafx.scene.media.MediaPlayer;
import javafx.util.Duration;
import app.unichat.support.Os;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Function;

/** Makes a player for a file and says so when it can't play: a damaged file may report nothing and just never get ready. */
final class MediaPlayers {
    private static final Duration READY_WITHIN = Duration.seconds(5);
    /** How often JavaFX's player tells its time, in the clock's ms (measured on Windows and macOS: 100). */
    static final double TICK_MS = 100;
    /** The platform's codes in an error's text: {@code ERROR_…} names, hex results. */
    private static final java.util.regex.Pattern CODE = java.util.regex.Pattern.compile("\\bERROR_[A-Z0-9_]{1,60}\\b|\\b0x[0-9A-Fa-f]{4,8}\\b");
    /** What names a file in an error's text (an address, a path): taken out before the codes are looked for. */
    private static final java.util.regex.Pattern PLACE = java.util.regex.Pattern.compile("\\S*[/\\\\]\\S*");
    /** How long a player let go may take to say it stopped before it's disposed anyway. */
    private static final Duration STOPPED_WITHIN = Duration.seconds(5);
    /**
     * Players asked to play ({@link #play}) and not yet heard PLAYING: that PLAYING may still be on its way, and
     * JavaFX starts its time-update timer again when it comes, disposed or not. FX thread.
     */
    private static final java.util.Set<MediaPlayer> ASKED = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    /** Players whose error was said (their media's or their own): {@link #letGo} needn't wait for one not ready. FX thread. */
    private static final java.util.Set<MediaPlayer> FAILED = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    /** Players disposed at that limit, never heard stopped. */
    private static final java.util.Set<MediaPlayer> UNHEARD =
            java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>()));

    /** Whether {@code p} was disposed at the limit, never heard stopped (tests: none should be). */
    static boolean unheard(MediaPlayer p) { return UNHEARD.contains(p); }

    /**
     * {@code p} plays (one not ready yet, once it is): every play goes through here (ArchitectureTest), so {@link #letGo}
     * knows whether one is on its way. FX thread.
     */
    static void play(MediaPlayer p) {
        ASKED.add(p);
        p.play();
    }

    /** Letting players go: never on the FX thread, which waited on a native player's end with every frame. */
    static final java.util.concurrent.ExecutorService LET_GO =
            java.util.concurrent.Executors.newSingleThreadExecutor(app.unichat.support.Threads.daemon("media-let-go"));

    /** Told of each player as it's about to be disposed, on {@link #LET_GO} (tests). */
    private static volatile Consumer<MediaPlayer> disposing = p -> { };

    /** {@code hook} is told of each player about to be disposed (tests). */
    static void beforeDisposing(Consumer<MediaPlayer> hook) { disposing = hook; }

    /** Told why, each time JavaFX's player fails a file (tests: on Windows it fails a good one now and then). */
    private static volatile Consumer<String> failing = why -> { };

    /**
     * {@code hook} is told why, each time JavaFX's player fails a file: an error, never ready, an early end, a stall
     * (tests).
     */
    static void whenFailing(Consumer<String> hook) { failing = hook; }

    /** Why {@link #open} fails a file as JavaFX would, with no player, or null (tests: a player that fails a few times). */
    private static volatile Function<Path, @Nullable String> refused = f -> null;

    /** {@link #open} fails each file {@code why} gives a reason for, with it (tests; {@code f -> null} for none). */
    static void refusing(Function<Path, @Nullable String> why) { refused = why; }
    /** Players made and not yet disposed, with their files: each holds its file open (Windows won't delete it meanwhile). */
    private static final java.util.Map<MediaPlayer, Path> OPEN = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /**
     * How many players hold a file in {@code dir} now (a test waits for none of its own before its folder goes). Its own
     * only: one another test left open made every later test wait to the limit (CI's ui-headless, 45 minutes).
     */
    static int holding(Path dir) {
        synchronized (OPEN) {
            return (int) OPEN.values().stream().filter(f -> f.startsWith(dir)).count();
        }
    }

    /** The status of each player not yet disposed, and whether it's let go: what a test's wait that's never met says (tests). */
    static String statuses() {
        synchronized (OPEN) {
            return OPEN.keySet().stream().map(p -> p.getStatus() + (LET_GO_ALREADY.contains(p) ? " (let go)" : "")).toList().toString();
        }
    }

    /** Lets go of every player not yet disposed (tests: what a run stopped half-way left open). FX thread. */
    static void letGoEvery() {
        java.util.List<MediaPlayer> open;
        synchronized (OPEN) {
            open = java.util.List.copyOf(OPEN.keySet());
        }
        open.forEach(MediaPlayers::letGo);
    }

    /** Players already let go: a second {@link #letGo} (a viewer closed after its player failed) does nothing. FX thread. */
    private static final java.util.Set<MediaPlayer> LET_GO_ALREADY = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    private MediaPlayers() {}

    /** Whether {@code p} was let go ({@link #letGo}): nothing of it is watched any more. FX thread. */
    static boolean isLetGo(MediaPlayer p) { return LET_GO_ALREADY.contains(p); }

    /**
     * {@code p} is let go: stopped here, on the FX thread, then disposed off it once it said so ({@link #LET_GO}: a native
     * player's end can take its time, the sound device). JavaFX updates a player's time from a timer on the FX thread,
     * which a PLAYING status (each loop of a GIF) starts again; disposed elsewhere meanwhile, that update read the native
     * player dispose had emptied ("this.gstMedia is null", Windows). Stopped and heard stopped first, nothing starts it
     * again, so disposing can't race it. One that wasn't playing (paused, ready, not ready yet) is stopped at once and
     * may never say so (Linux): one not ready yet goes once it's ready, one paused or ready at once unless a play was
     * asked for ({@link #play}) and not yet heard. FX thread.
     */
    static void letGo(MediaPlayer p) {
        if (!Platform.isFxApplicationThread()) throw new IllegalStateException("A player is let go from the FX thread");
        if (!LET_GO_ALREADY.add(p)) return;
        p.setCycleCount(1); // its end no longer starts it again
        p.setOnRepeat(null);
        p.setOnEndOfMedia(null);
        p.setOnReady(null); // not ready yet: whoever opened it won't play it once it is (AudioPlayback plays at READY)
        p.setAutoPlay(false); // nor will it start by itself
        MediaPlayer.Status was = p.getStatus();
        if (nothingToWaitFor(was, FAILED.contains(p))) {
            dispose(p);
            return;
        }
        // Paused or ready, with no PLAYING on its way (none asked for and unheard; nothing plays by autoplay, ArchitectureTest):
        // no time update runs (none started, or paused), so it's disposed at once (Linux: one ready that never played says
        // nothing more after a stop; it waited out the limit). Not stopped first: JavaFX's STOPPED for that stop came after
        // dispose's DISPOSED and overwrote it (the Mac, one in five), a player gone saying it was only stopped.
        if (!ASKED.contains(p) && (was == MediaPlayer.Status.PAUSED || was == MediaPlayer.Status.READY)) {
            dispose(p);
            return;
        }
        // Not ready yet: the stop below drops any play asked for, so at READY it has never played and never will. On
        // Linux a stop then says nothing more (no STOPPED): READY itself is the end of it (CI waited for good).
        boolean neverReady = was == null || was == MediaPlayer.Status.UNKNOWN;
        boolean[] gone = {false};
        PauseTransition deadline = new PauseTransition(STOPPED_WITHIN);
        Runnable once = () -> {
            if (gone[0]) return;
            gone[0] = true;
            deadline.stop();
            dispose(p);
        };
        p.statusProperty().addListener((o, a, st) -> { // lesson-ok: player-status-heard-off-fx, it ignores DISPOSED and acts on the FX thread only
            if (gone[0] || !Platform.isFxApplicationThread()) return;
            if (stopped(st) || (neverReady && st == MediaPlayer.Status.READY)) once.run();
            else if (st != MediaPlayer.Status.UNKNOWN) p.stop(); // ready, or a PLAYING already on its way: stopped (again)
        });
        deadline.setOnFinished(e -> {
            if (!gone[0]) UNHEARD.add(p);
            once.run();
        });
        deadline.play();
        p.stop();
    }

    /**
     * Whether a player let go at {@code was} is disposed at once: one stopped, or one that failed ({@code failed}, its
     * error said) before it got ready, which never will and may say nothing more. On Windows one failed with
     * ERROR_MEDIA_INVALID waited out {@link #STOPPED_WITHIN}, and the next try, the conversion or the failure screen
     * came 5 s late (CI run 53016596702: "after 5218 ms"). One that failed while it played still says PLAYING: JavaFX's
     * timer may still update its time, so it's stopped and heard first, as any playing one.
     */
    static boolean nothingToWaitFor(MediaPlayer.@Nullable Status was, boolean failed) {
        return (failed && (was == null || was == MediaPlayer.Status.UNKNOWN)) || stopped(was);
    }

    /**
     * A status no time update follows: nothing more to wait for before disposing. Not one still to get ready (null,
     * UNKNOWN): asked to play, it would start at READY and race its dispose; it's stopped then, or disposed at the deadline.
     */
    private static boolean stopped(MediaPlayer.@Nullable Status st) {
        return st == MediaPlayer.Status.STOPPED || st == MediaPlayer.Status.HALTED || st == MediaPlayer.Status.DISPOSED;
    }

    private static void dispose(MediaPlayer p) {
        LET_GO.execute(() -> {
            try {
                disposing.accept(p);
                p.dispose(); // lesson-ok: player-dispose-on-fx, this is the thread it's for
            } finally {
                OPEN.remove(p);
                if (Os.windows()) FileRelease.disposed(); // its file is closed only by a collection
            }
        });
    }

    /**
     * {@code heard} is told each status {@code p} reaches, but not its last: let go off the FX thread
     * ({@link #letGo}), a player says DISPOSED on that thread, where nothing on screen may be touched.
     */
    static void onStatus(MediaPlayer p, Consumer<MediaPlayer.Status> heard) {
        p.statusProperty().addListener((o, a, st) -> { // lesson-ok: player-status-heard-off-fx, the one that filters it
            if (st != MediaPlayer.Status.DISPOSED) heard.accept(st);
        });
    }

    /**
     * Returns the player, or null after calling {@code onFailure} with why (which may also run later, on the FX thread):
     * the kind of JavaFX's error, never its text, which names the file.
     */
    static @Nullable MediaPlayer open(Path file, Consumer<String> onFailure) {
        String refuse = refused.apply(file);
        if (refuse != null) {
            onFailure.accept(refuse);
            return null;
        }
        Media media;
        MediaPlayer player;
        try {
            media = new Media(file.toUri().toString());
            player = new MediaPlayer(media);
            OPEN.put(player, file);
        } catch (MediaException e) {
            failing.accept(String.valueOf(e.getType()));
            onFailure.accept(String.valueOf(e.getType()));
            return null;
        } catch (IllegalArgumentException e) {
            onFailure.accept("refused");
            return null;
        }
        boolean[] told = {false};
        Consumer<String> once = why -> {
            if (told[0]) return;
            told[0] = true;
            failing.accept(why);
            onFailure.accept(why);
        };
        player.statusProperty().addListener((o, a, st) -> { // lesson-ok: player-status-heard-off-fx, FX thread only, it touches no screen
            // Its play arrived. Not at STOPPED: one from a stop before the play may still come ahead of its PLAYING.
            if (Platform.isFxApplicationThread() && st == MediaPlayer.Status.PLAYING) ASKED.remove(player);
        });
        media.setOnError(() -> {
            FAILED.add(player);
            once.accept(kind(media.getError()));
        });
        player.setOnError(() -> {
            FAILED.add(player);
            once.accept(kind(player.getError()));
        });
        PauseTransition ready = new PauseTransition(READY_WITHIN);
        ready.setOnFinished(e -> {
            MediaPlayer.Status st = player.getStatus();
            // Null, not UNKNOWN, is what a damaged file leaves it at.
            if (st == null || st == MediaPlayer.Status.UNKNOWN) once.accept("never ready");
        });
        ready.play();
        return player;
    }

    private static String kind(@Nullable MediaException e) {
        return e == null ? "error" : kind(e.getType(), e.getMessage());
    }

    /**
     * The kind of JavaFX's error and the platform's own codes in its text ({@code ERROR_…} names, hex results): "UNKNOWN"
     * alone said nothing of why Windows' player failed. Never the rest of the text, which names the file.
     */
    static String kind(MediaException.Type type, @Nullable String message) {
        java.util.Set<String> codes = new java.util.LinkedHashSet<>();
        java.util.regex.Matcher m = CODE.matcher(message == null ? "" : PLACE.matcher(message).replaceAll(" "));
        while (m.find()) codes.add(m.group());
        return codes.isEmpty() ? String.valueOf(type) : type + " " + String.join(" ", codes);
    }

    /** How far a player was heard to go this time round, for {@link #endsEarlyOrStalls}. */
    static final class Reached {
        private double most;

        /** The person moved it to {@code to}: an end right after a seek to it is no early end. Unknown (not ready): nothing. */
        void seekedTo(Duration to) {
            if (Double.isFinite(to.toMillis())) most = Math.max(most, to.toMillis());
        }

        /** The most heard this time round, in ms (tests). */
        double most() { return most; }

        /** It starts over from the beginning ("watch again"): a new time round. */
        void restarted() {
            most = 0;
        }
    }

    /**
     * {@code p}'s end, or a loop's, that comes before half of it was seen to play goes to {@code broke} ("ended early")
     * instead of the handlers it has now (call after setting them): on Windows JavaFX's player said "end" within a
     * second of 1 to 6 s clips with the picture nearly still, and one looped "end" every 30 ms. Its time is the most it
     * was heard at this time round (a tick every {@link #TICK_MS} of the clock, so at 2x up to twice that of the clip goes
     * by unheard before an end; a seek isn't heard: whoever seeks says so, {@link Reached#seekedTo}), measured against one
     * time round ({@code getCycleDuration}: a looping player's total is
     * INDEFINITE). One that says PLAYING with its time standing still ({@link StallWatch}: Windows, a loop that never
     * started over) goes there too ("stalled"). Each is told to {@link #whenFailing}'s hook. FX thread.
     */
    static Reached endsEarlyOrStalls(MediaPlayer p, Consumer<String> broke) {
        Reached r = new Reached();
        Consumer<String> broken = why -> {
            failing.accept(why);
            broke.accept(why);
        };
        p.currentTimeProperty().addListener((o, a, now) -> r.most = Math.max(r.most, now.toMillis()));
        Runnable ended = p.getOnEndOfMedia();
        Runnable repeated = p.getOnRepeat();
        p.setOnEndOfMedia(() -> {
            if (early(r.most, p.getCycleDuration(), p.getRate())) broken.accept("ended early");
            else if (ended != null) ended.run();
        });
        p.setOnRepeat(() -> {
            boolean soon = early(r.most, p.getCycleDuration(), p.getRate());
            r.most = 0;
            if (soon) broken.accept("ended early");
            else if (repeated != null) repeated.run();
        });
        StallWatch.watch(p, broken);
        return r;
    }

    /**
     * Whether an end after {@code playedMs} of {@code total} heard, played at {@code rate}, came early: before half of it,
     * its length known. What played since the last tick wasn't heard: a tick's worth of the clip at its speed is counted.
     */
    static boolean early(double playedMs, @Nullable Duration total, double rate) {
        double ms = total == null ? Double.NaN : total.toMillis();
        return ms > 0 && !Double.isInfinite(ms) && playedMs + TICK_MS * Math.max(0, rate) < ms / 2;
    }
}
