package app.unichat.ui.settings;

import app.unichat.api.Core;
import app.unichat.ui.desktop.DockIcon;
import app.unichat.ui.timeline.AiReplyButton;
import app.unichat.support.I18n;

/**
 * Settings that changed from outside while Unichat runs (another computer, through the cloud), applied at once, as if
 * chosen in Ajustes: most are read when used and need nothing; these were read once, and get what Ajustes does for
 * each (the global shortcut is the core's tray's: it hears its setting itself). The language last, since it rebuilds the window. Discord's photo cleanup runs when the server starts.
 */
public final class SyncedSettings {
    private SyncedSettings() {}

    /** On the UI thread. {@code redraw}: the window, as Ajustes redraws it (theme, lists, the open chat). */
    public static void apply(Runnable redraw) {
        AiReplyButton.SHOWN.set(Core.ai().enabled());
        DockIcon.settingChanged();
        Core.updates().settingChanged();
        redraw.run();
        String page = SettingsWindow.currentPage(); // null: no window open
        if (page != null) SettingsWindow.select(page); // its controls show the new values
        I18n.use(System.getProperty("unichat.language", Core.preferences().language()));
    }
}
