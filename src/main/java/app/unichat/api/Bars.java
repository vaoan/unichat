package app.unichat.api;

import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * What one window shows around its list, as the core says it: the banner on top (the connection, the disk), the task
 * bars under it (work going on), the accounts that need a hand and a newer Unichat at the list's foot, and the toasts. A window draws them as they come,
 * again at each {@link #onChanged}, and tells the core what the person pressed.
 */
public interface Bars {
    /** The line on top: what's behind (connecting, the disk), an {@code error} when nothing new arrives meanwhile. */
    record Banner(String text, boolean error) {}

    /**
     * An account that isn't working: its {@code line}, the whole {@code detail} (a tooltip, a screen reader) and, when
     * only the person can fix it, the button's text {@code fix} and its name for a screen reader {@code fixA11y}
     * ("" for both when it fixes itself). {@code dismiss} is the spoken name of its cross when the person may dismiss it
     * ({@link #dismissAlert}), "" when it can't be.
     */
    record AccountAlert(Network network, String line, String detail, String fix, String fixA11y, String dismiss) {
        /** One the person can't dismiss. */
        public AccountAlert(Network network, String line, String detail, String fix, String fixA11y) {
            this(network, line, detail, fix, fixA11y, "");
        }
    }

    /** A newer Unichat: its line, the download's text and name, the dismiss button's name and the page it opens. */
    record UpdateLine(String text, String download, String downloadA11y, String dismiss, String address) {}

    /** A line said for a while: {@code millis}, or {@code reducedMotionMillis} where motion is reduced. */
    record Toast(String text, long millis, long reducedMotionMillis) {}

    /**
     * A bar of work going on, as the core words it. {@code id}: {@code uploads}, {@code exploring}, {@code waking},
     * {@code protection} or {@code olderChats}. {@code icon} names what leads it ({@code image}, {@code video},
     * {@code file}, {@code done}, {@code failed}, {@code download}, {@code archive}, {@code shield}, or "chat" for chats), and
     * {@code picture} is the picture going up, when one is. {@code what} and {@code detail} (a file's name) say what's
     * done; {@code where} is the chat's link ({@code whereA11y} its spoken name), which opens {@code chatId} through
     * {@link ChatList#openChat}; {@code stage} is the step under the bar; {@code count} the big number and
     * {@code countDetail} the small one under it. {@code done} is from 0 to 1, -1 while it moves without a count, or null
     * for no bar. {@code a11y} is all of it for a screen reader, and {@code actions} its buttons, none for
     * none ({@code cancel}, {@code close}, or {@code stop:<chatId>} for the chat whose past is explored).
     */
    record TaskLine(String id, String icon, @Nullable Path picture, String what, String detail, String where, String whereA11y,
                    @Nullable String chatId, String stage, String count, String countDetail, @Nullable Double done, String a11y,
                    List<TaskAction> actions) {}

    /** A task bar's button: its id (the core's), its label, its spoken name and whether it can be pressed now. */
    record TaskAction(String id, String label, String a11y, boolean enabled) {}

    /** The banner, or null when all is up to date. */
    @Nullable Banner banner();

    /** The accounts that need attention, those that need the person first. */
    List<AccountAlert> alerts();

    /** A newer Unichat to tell about, or null. */
    @Nullable UpdateLine update();

    /** The task bars to show now, in their order (none: nothing going on). */
    List<TaskLine> tasks();

    /**
     * The person pressed {@code actionId} on the task bar {@code taskId}: done when that bar offers it now, enabled;
     * refused with the words to show otherwise (the work moved on meanwhile).
     */
    CompletableFuture<Void> actOnTask(String taskId, String actionId);

    /** "Not now" for the update said: it isn't offered again, a later one will be. */
    void dismissUpdate();

    /** The person pressed an alert's fix: the window's sheet becomes the settings' new account for {@code n}. */
    void fixAlert(Network n);

    /**
     * The person dismissed {@code n}'s alert (one with a {@link AccountAlert#dismiss}): it isn't said again until what it
     * says changes. Nothing for an alert that can't be dismissed.
     */
    void dismissAlert(Network n);

    /** Hears that the banner, the task bars, the alerts or the update changed (ask them again); null stops. */
    void onChanged(@Nullable Runnable listener);

    /** Hears each toast for this window: first the preferences' warning, if there is one; null stops. */
    void onToast(@Nullable Consumer<Toast> listener);
}
