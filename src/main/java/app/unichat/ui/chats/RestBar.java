package app.unichat.ui.chats;

import app.unichat.service.ArchiveWaking;
import app.unichat.service.ArchiveWaking.Step;
import app.unichat.service.ArchiveWaking.Waking;
import app.unichat.support.I18n;
import app.unichat.ui.FxCoalescer;
import app.unichat.ui.Icons;
import app.unichat.ui.Nodes;
import app.unichat.ui.TaskBar;
import javafx.animation.PauseTransition;
import javafx.scene.AccessibleRole;
import javafx.util.Duration;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * On top of the window while what rested wakes (archived Discord servers and channels, {@link ArchiveWaking}): chats
 * catching up, N of M; a server opened in the archive receiving everything again; a catch-up that couldn't finish; then
 * "Al día" for a few seconds. Hidden otherwise. Reachable with Tab, and a screen reader says it all.
 */
public final class RestBar extends TaskBar {
    /** How long "Al día" stays. */
    private static final Duration UP_TO_DATE = Duration.seconds(4);

    private final Supplier<@Nullable Waking> state;
    private final Consumer<Runnable> unlisten;
    private final Consumer<Runnable> later;
    /** Changes come from the service's thread: one redraw per frame. */
    private final FxCoalescer redraw = new FxCoalescer(this::refresh);
    private final Runnable listener = redraw::request;
    /** This bar saw something wake, so its end is worth saying. */
    private boolean sawWaking;
    /** The end being said ("Al día"), until a moment has passed. */
    private @Nullable Waking saying;
    private boolean disposed;

    /**
     * What wakes in the session: whether the archive is open, and what's opened in it, is the core's to tell
     * ({@code service/ArchiveOpen}), from what every window shows.
     */
    public RestBar(ArchiveWaking svc) {
        this(svc::waking, svc::addWakingListener, svc::removeWakingListener, RestBar::afterAMoment);
    }

    /** What it shows, as functions; {@code later} runs a job once "Al día" has been seen long enough. */
    RestBar(Supplier<@Nullable Waking> state, Consumer<Runnable> listen, Consumer<Runnable> unlisten, Consumer<Runnable> later) {
        super("rest-bar");
        this.state = state;
        this.unlisten = unlisten;
        this.later = later;
        lead.getChildren().setAll(Icons.icon(Icons.ARCHIVE, 20));
        stage.setWrapText(true);
        what.setWrapText(true);
        setFocusTraversable(true);
        setAccessibleRole(AccessibleRole.TEXT);
        listen.accept(listener);
        Waking now = state.get();
        sawWaking = now != null && now.step() != Step.DONE;
        refresh();
    }

    /** The service outlives this bar (the window is rebuilt on a language change). */
    public void dispose() {
        disposed = true;
        unlisten.accept(listener);
    }

    private static void afterAMoment(Runnable job) {
        PauseTransition p = new PauseTransition(UP_TO_DATE);
        p.setOnFinished(e -> job.run());
        p.play();
    }

    void refresh() {
        Waking w = state.get();
        boolean waking = w != null && w.step() != Step.DONE;
        if (waking) sawWaking = true;
        if (w != null && w.step() == Step.DONE && sawWaking) {
            sawWaking = false;
            saying = w;
            later.accept(() -> {
                if (saying != w || disposed) return;
                saying = null;
                refresh();
            });
        }
        boolean upToDate = w != null && w == saying;
        Nodes.show(this, waking || upToDate);
        if (w != null && (waking || upToDate)) show(w, upToDate);
    }

    /** What {@code w} says, or that all is up to date. */
    private void show(Waking w, boolean upToDate) {
        boolean server = !upToDate && w.step() == Step.SERVER;
        boolean counts = !upToDate && !server;
        what.setText(upToDate ? I18n.t("restBar.done") : server ? I18n.t("restBar.server", w.server())
                : I18n.t(w.step() == Step.RETRYING ? "restBar.retrying" : "restBar.waking"));
        stage.setText(counts ? I18n.t("restBar.chats") : "");
        big.setText(counts ? I18n.t("restBar.count", w.done(), w.total()) : "");
        bar.setProgress(upToDate ? 1 : server ? javafx.scene.control.ProgressBar.INDETERMINATE_PROGRESS : w.fraction());
        setAccessibleText(String.join(" ", what.getText(), stage.getText(), big.getText()).strip());
        tidy();
    }
}
