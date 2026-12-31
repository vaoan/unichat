package app.unichat.ui.settings;

import app.unichat.api.Appearance;
import app.unichat.support.I18n;
import app.unichat.ui.LetGo;
import app.unichat.ui.Showing;
import app.unichat.ui.Theme;
import app.unichat.ui.desktop.DockIcon;
import app.unichat.ui.timeline.AiReplyButton;
import javafx.application.Platform;
import javafx.scene.Node;
import org.jspecify.annotations.Nullable;

/**
 * The Java window following the look the core gives it ({@link Appearance}): a choice in any window, or one from
 * another computer, applied here at once, as Ajustes always did. The language last, since it rebuilds the window.
 */
public final class LookFollower {
    private LookFollower() {}

    /**
     * Applies each new {@code look} on the UI thread, then {@code redraw}s the window, while {@code node} can be seen: a
     * look told while nobody sees it (closed, minimised) waits, and only the last one is applied once it's seen again, so
     * a window left behind never puts back a language or a theme someone changed since. What's returned stops it (a core
     * gone, quietly). UI thread.
     */
    public static Runnable followWhileSeen(Node node, Appearance look, Runnable redraw) {
        Waiting waiting = new Waiting(redraw);
        look.onChanged(l -> Platform.runLater(() -> waiting.told(l)));
        Showing.Watch watch = Showing.whileShowing(node, waiting::seen, waiting::unseen);
        return () -> {
            watch.cancel();
            LetGo.quietly("The look", () -> look.onChanged(null));
        };
    }

    /** The look told while the window wasn't seen, applied when it is. UI thread only. */
    private static final class Waiting {
        private final Runnable redraw;
        private boolean seen;
        private Appearance.@Nullable Look last;

        Waiting(Runnable redraw) { this.redraw = redraw; }

        void told(Appearance.Look l) {
            if (seen) apply(l, redraw);
            else last = l;
        }

        void seen() {
            seen = true;
            Appearance.Look l = last;
            last = null;
            if (l != null) apply(l, redraw);
        }

        void unseen() { seen = false; }
    }

    /** {@code l} applied now: the theme, the AI's buttons, the Dock, the window drawn again, and its language. UI thread. */
    public static void apply(Appearance.Look l, Runnable redraw) {
        Theme.applyAll(l);
        AiReplyButton.SHOWN.set(l.aiButtons());
        DockIcon.settingChanged();
        redraw.run();
        if (!l.language().equals(I18n.locale().getLanguage())) I18n.use(l.language());
    }
}
