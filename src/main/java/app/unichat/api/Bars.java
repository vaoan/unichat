package app.unichat.api;

import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;

/**
 * What one window shows around its list, as the core says it: the banner on top (the connection, the disk), the
 * accounts that need a hand and a newer Unichat at the list's foot, and the toasts. A window draws them as they come,
 * again at each {@link #onChanged}, and tells the core what the person pressed.
 */
public interface Bars {
    /** The line on top: what's behind (connecting, the disk), an {@code error} when nothing new arrives meanwhile. */
    record Banner(String text, boolean error) {}

    /**
     * An account that isn't working: its {@code line}, the whole {@code detail} (a tooltip, a screen reader) and, when
     * only the person can fix it, the button's text {@code fix} and its name for a screen reader {@code fixA11y}
     * ("" for both when it fixes itself).
     */
    record AccountAlert(Network network, String line, String detail, String fix, String fixA11y) {}

    /** A newer Unichat: its line, the download's text and name, the dismiss button's name and the page it opens. */
    record UpdateLine(String text, String download, String downloadA11y, String dismiss, String address) {}

    /** A line said for a while: {@code millis}, or {@code reducedMotionMillis} where motion is reduced. */
    record Toast(String text, long millis, long reducedMotionMillis) {}

    /** The banner, or null when all is up to date. */
    @Nullable Banner banner();

    /** The accounts that need attention, those that need the person first. */
    List<AccountAlert> alerts();

    /** A newer Unichat to tell about, or null. */
    @Nullable UpdateLine update();

    /** "Not now" for the update said: it isn't offered again, a later one will be. */
    void dismissUpdate();

    /** The person pressed an alert's fix: the window's sheet becomes the settings' new account for {@code n}. */
    void fixAlert(Network n);

    /** Hears that the banner, the alerts or the update changed (ask them again); null stops. */
    void onChanged(@Nullable Runnable listener);

    /** Hears each toast for this window: first the preferences' warning, if there is one; null stops. */
    void onToast(@Nullable Consumer<Toast> listener);
}
