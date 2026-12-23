package app.unichat.ui.settings;

import app.unichat.api.Appearance;
import app.unichat.support.I18n;
import app.unichat.ui.LetGo;
import app.unichat.ui.Theme;
import app.unichat.ui.desktop.DockIcon;
import app.unichat.ui.timeline.AiReplyButton;
import javafx.application.Platform;

/**
 * The Java window following the look the core gives it ({@link Appearance}): a choice in any window, or one from
 * another computer, applied here at once, as Ajustes always did. The language last, since it rebuilds the window.
 */
public final class LookFollower {
    private LookFollower() {}

    /** Applies each new {@code look} on the UI thread, then {@code redraw}s the window; what's returned stops it (a core gone, quietly). */
    public static Runnable follow(Appearance look, Runnable redraw) {
        look.onChanged(l -> Platform.runLater(() -> apply(l, redraw)));
        return () -> LetGo.quietly("The look", () -> look.onChanged(null));
    }

    /** {@code l} applied now: the theme, the AI's buttons, the Dock, the window drawn again, and its language. UI thread. */
    public static void apply(Appearance.Look l, Runnable redraw) {
        Theme.applyAll();
        AiReplyButton.SHOWN.set(l.aiButtons());
        DockIcon.settingChanged();
        redraw.run();
        if (!l.language().equals(I18n.locale().getLanguage())) I18n.use(l.language());
    }
}
