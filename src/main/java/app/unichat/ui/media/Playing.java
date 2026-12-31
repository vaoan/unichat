package app.unichat.ui.media;

import app.unichat.ui.FxCoalescer;
import app.unichat.ui.Showing;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.util.Duration;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

import app.unichat.ui.media.AnimatedImage.Frames;
import app.unichat.ui.media.AnimatedImage.Source;

/**
 * A view's animation: moving while its window shows it on screen and {@link AnimationBudget} has room, its frames let
 * go otherwise (when they can be read again) and read again on coming back.
 */
final class Playing {
    /** Animations holding frames they can read again, by which a rebuilt view finds them ({@link #held}). FX thread. */
    private static final java.util.Set<Playing> HOLDING = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    /** Frames of {@code file} at that size some view holds now, or null. FX thread. */
    static @Nullable Frames held(Path file, int maxW, int maxH, long maxBytes) {
        for (Playing p : HOLDING) {
            Frames f = p.frames;
            Source s = p.source;
            if (f != null && s != null && s.is(file, maxW, maxH, maxBytes)) return f;
        }
        return null;
    }

    private final ImageView view;
    private final AnimationBudget budget;
    private final @Nullable Source source;
    private final long bytes;
    private final FxCoalescer recheck;
    private final javafx.beans.value.ChangeListener<javafx.scene.transform.Transform> moved;
    private @Nullable Frames frames;
    private @Nullable Timeline timeline;
    private boolean showing;
    private boolean loading;
    private boolean ended;
    /** Budget taken for frames being read again, not yet moving. */
    private boolean reserved;
    /** Out of sight: its frames go at the next look unless it's back by then. */
    private boolean lettingGo;
    /** Whether it can be seen; cancelled when the view is handed another animation. */
    private Showing.@Nullable Watch watch;

    private Playing(ImageView view, Frames frames, AnimationBudget budget) {
        this.view = view;
        this.budget = budget;
        this.frames = frames;
        this.source = frames.source();
        this.bytes = frames.bytes();
        if (source != null) HOLDING.add(this);
        this.recheck = new FxCoalescer(this::follow);
        this.moved = (o, before, now) -> recheck.request();
    }

    /** {@code frames} in {@code view}, following it: only while it can be seen (a closed viewer keeps its scene, and its GIF ran on for good, holding the budget). */
    static Playing start(ImageView view, Frames frames, AnimationBudget budget) {
        Playing p = new Playing(view, frames, budget);
        p.watch = Showing.whileShowing(view, p::shown, p::hidden);
        // Not seen yet (built away from the screen, or never shown): it goes the way of one out of sight, or nothing
        // would ever let its frames go (49 stickers held 258 MB). Shown in time, it keeps them.
        if (!p.showing) p.follow();
        return p;
    }

    boolean inScene(javafx.scene.Scene scene) { return view.getScene() == scene; }

    /** Looks again whether it can be seen (a sheet covered its window or left). */
    void look() { recheck.request(); }

    boolean holds() { return frames != null; }

    boolean moving() { return running(); }

    void shown() {
        showing = true;
        AnimatedImage.SHOWN.add(this);
        view.localToSceneTransformProperty().addListener(moved); // scrolled into or out of view
        follow();
    }

    void hidden() {
        showing = false;
        AnimatedImage.SHOWN.remove(this);
        view.localToSceneTransformProperty().removeListener(moved);
        follow();
    }

    /** Moves when it can be seen and fits the budget; otherwise stops, and lets its frames go if they can be read again. */
    private void follow() {
        boolean wanted = !ended && showing && AnimatedImage.seen(view);
        if (wanted) lettingGo = false;
        if (wanted && !running()) {
            // Its room is taken before its frames are read again: past the budget, every look (a scroll step, a
            // sheet closing, the window back) read them and threw them away.
            Frames f = frames;
            if (f == null) {
                if (!reserved && budget.take(bytes)) {
                    reserved = true;
                    reload();
                }
            } else if (reserved || budget.take(bytes)) {
                reserved = false;
                timeline(f).play();
            } else {
                letGo();
            }
        } else if (!wanted) {
            if (running() || reserved) budget.release(bytes);
            reserved = false;
            Timeline t = timeline;
            if (t != null) t.stop();
            // Let go a moment later: a row built again asks for these same frames in the same layout ({@link #decoded}).
            if (lettingGo) {
                letGo();
            } else {
                lettingGo = true;
                recheck.request();
            }
        }
    }

    private boolean running() {
        Timeline t = timeline;
        return t != null && t.getStatus() == Animation.Status.RUNNING;
    }

    private Timeline timeline(Frames shown) {
        Timeline made = timeline;
        if (made != null) return made;
        Timeline t = new Timeline();
        timeline = t;
        double at = 0;
        for (int i = 0; i < shown.images().size(); i++) {
            Image img = shown.images().get(i);
            t.getKeyFrames().add(new KeyFrame(Duration.millis(at), e -> {
                // Off screen (scrolled away, hidden tab, window minimized): no new frame, so nothing gets redrawn.
                // Every running animation used to repaint the window ~60 times a second (a third of a core).
                if (AnimatedImage.onScreen(view)) view.setImage(img);
            }));
            at += shown.durationsMs().get(i);
        }
        t.getKeyFrames().add(new KeyFrame(Duration.millis(at)));
        t.setCycleCount(Timeline.INDEFINITE);
        return t;
    }

    /** Keeps only the picture on screen; nothing to let go when the frames can't be read again. */
    private void letGo() {
        if (source == null && !ended) return;
        timeline = null;
        frames = null;
        HOLDING.remove(this);
    }

    private void reload() {
        if (loading) return;
        loading = true;
        AnimatedImage.RELOADS.incrementAndGet();
        AnimatedImage.DECODER.execute(() -> {
            Frames again;
            try {
                again = Objects.requireNonNull(source, "frames go only when they can be read again").decode();
            } catch (IOException e) {
                again = null; // the file went (cache trimmed): it stays still
            }
            Frames read = again;
            javafx.application.Platform.runLater(() -> {
                loading = false;
                if (read == null || !read.animated() || ended) {
                    if (reserved) budget.release(bytes);
                    reserved = false;
                    return;
                }
                frames = read;
                if (source != null) HOLDING.add(this);
                follow();
            });
        });
    }

    /** Replaced by another animation: stopped, and no longer following the view's window. */
    void end() {
        Showing.Watch w = watch;
        if (w != null) w.cancel();
        hidden();
        ended = true;
    }
}
