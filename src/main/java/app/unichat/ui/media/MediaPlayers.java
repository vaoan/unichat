package app.unichat.ui.media;

import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.scene.media.Media;
import javafx.scene.media.MediaException;
import javafx.scene.media.MediaPlayer;
import javafx.util.Duration;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.function.Consumer;

/** Makes a player for a file and says so when it can't play: a damaged file may report nothing and just never get ready. */
final class MediaPlayers {
    private static final Duration READY_WITHIN = Duration.seconds(5);
    /** How long a player let go may take to say it stopped before it's disposed anyway (a test waits for good). */
    private static volatile Duration stoppedWithin = Duration.seconds(5);

    /** Another limit to {@link #letGo}'s wait (tests: one that only the stop ends). */
    static void stoppedWithin(Duration d) { stoppedWithin = d; }

    /** Letting players go: never on the FX thread, which waited on a native player's end with every frame. */
    static final java.util.concurrent.ExecutorService LET_GO =
            java.util.concurrent.Executors.newSingleThreadExecutor(app.unichat.support.Threads.daemon("media-let-go"));

    /** Told of each player as it's about to be disposed, on {@link #LET_GO} (tests). */
    private static volatile Consumer<MediaPlayer> disposing = p -> { };

    /** {@code hook} is told of each player about to be disposed (tests). */
    static void beforeDisposing(Consumer<MediaPlayer> hook) { disposing = hook; }
    /** Players made and not yet disposed: each holds its file open (Windows won't delete it meanwhile). */
    private static final java.util.concurrent.atomic.AtomicInteger LIVE = new java.util.concurrent.atomic.AtomicInteger();

    /** How many players hold a file now (tests wait for none before their files go). */
    static int live() { return LIVE.get(); }

    /** Players already let go: a second {@link #letGo} (a viewer closed after its player failed) does nothing. FX thread. */
    private static final java.util.Set<MediaPlayer> LET_GO_ALREADY = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    private MediaPlayers() {}

    /**
     * {@code p} is let go: stopped here, on the FX thread, then disposed off it once it said so ({@link #LET_GO}: a native
     * player's end can take its time, the sound device). JavaFX updates a player's time from a timer on the FX thread,
     * which a PLAYING status (each loop of a GIF) starts again; disposed elsewhere meanwhile, that update read the native
     * player dispose had emptied ("this.gstMedia is null", Windows). Stopped and heard stopped first, nothing starts it
     * again, so disposing can't race it. FX thread.
     */
    static void letGo(MediaPlayer p) {
        if (!Platform.isFxApplicationThread()) throw new IllegalStateException("A player is let go from the FX thread");
        if (!LET_GO_ALREADY.add(p)) return;
        p.setCycleCount(1); // its end no longer starts it again
        p.setOnRepeat(null);
        p.setOnEndOfMedia(null);
        p.setOnReady(null); // not ready yet: whoever opened it won't play it once it is (AudioPlayback plays at READY)
        if (stopped(p.getStatus())) {
            dispose(p);
            return;
        }
        boolean[] gone = {false};
        PauseTransition deadline = new PauseTransition(stoppedWithin);
        Runnable once = () -> {
            if (gone[0]) return;
            gone[0] = true;
            deadline.stop();
            dispose(p);
        };
        p.statusProperty().addListener((o, a, st) -> { // lesson-ok: player-status-heard-off-fx, it ignores DISPOSED and acts on the FX thread only
            if (gone[0] || !Platform.isFxApplicationThread()) return;
            if (stopped(st)) once.run();
            else if (st != MediaPlayer.Status.UNKNOWN) p.stop(); // ready, or a PLAYING already on its way: stopped (again)
        });
        deadline.setOnFinished(e -> once.run());
        deadline.play();
        p.stop();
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
                LIVE.decrementAndGet();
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
        Media media;
        MediaPlayer player;
        try {
            media = new Media(file.toUri().toString());
            player = new MediaPlayer(media);
            LIVE.incrementAndGet();
        } catch (MediaException e) {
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
            onFailure.accept(why);
        };
        media.setOnError(() -> once.accept(kind(media.getError())));
        player.setOnError(() -> once.accept(kind(player.getError())));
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
        return e == null ? "error" : String.valueOf(e.getType());
    }

    /** How far a player was heard to go this time round, for {@link #endsEarly}. */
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
     * {@code p}'s end, or a loop's, that comes before half of it was seen to play goes to {@code early} instead of the
     * handlers it has now (call after setting them): on Windows JavaFX's player said "end" within a second of 1 to 6 s
     * clips with the picture nearly still, and one looped "end" every 30 ms. Its time is the most it was heard at this
     * time round (a tick every 100 ms; a seek isn't heard: whoever seeks says so, {@link Reached#seekedTo}), measured
     * against one time round ({@code getCycleDuration}: a looping player's total is INDEFINITE). FX thread.
     */
    static Reached endsEarly(MediaPlayer p, Runnable early) {
        Reached r = new Reached();
        p.currentTimeProperty().addListener((o, a, now) -> r.most = Math.max(r.most, now.toMillis()));
        Runnable ended = p.getOnEndOfMedia();
        Runnable repeated = p.getOnRepeat();
        p.setOnEndOfMedia(() -> {
            if (early(r.most, p.getCycleDuration())) early.run();
            else if (ended != null) ended.run();
        });
        p.setOnRepeat(() -> {
            boolean soon = early(r.most, p.getCycleDuration());
            r.most = 0;
            if (soon) early.run();
            else if (repeated != null) repeated.run();
        });
        return r;
    }

    /** Whether an end after {@code playedMs} of {@code total} came early: before half of it, its length known. */
    static boolean early(double playedMs, @Nullable Duration total) {
        double ms = total == null ? Double.NaN : total.toMillis();
        return ms > 0 && !Double.isInfinite(ms) && playedMs < ms / 2;
    }
}
