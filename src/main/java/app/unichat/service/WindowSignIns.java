package app.unichat.service;

import app.unichat.api.SignIns;
import app.unichat.api.WindowState;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * One window's sign-in, while its sheet is the settings' {@code addAccount} page: the picker, or one network's way in
 * ({@link SignInPlans}) run as a {@link SignInRun}. A run that was left never shows anything again.
 */
final class WindowSignIns {
    private final String window;
    private final SignInWindows all;
    private @Nullable Network network;
    private boolean picking;
    private @Nullable SignInRun run;
    /** Which run may show: each new one, or leaving, makes the last one's screens stale. */
    private int turn;
    private SignIns.View view = SignIns.View.NONE;

    WindowSignIns(String window, SignInWindows all) {
        this.window = window;
        this.all = all;
    }

    synchronized SignIns.View view() { return view; }

    /** The window's sheet is the picker ({@code n} null) or {@code n}'s way in: it goes on if it already is. */
    void enter(@Nullable Network n) {
        SignInRun begun;
        synchronized (this) {
            if (n == null ? picking : n == network && run != null) return;
            stop();
            picking = n == null;
            network = n;
            if (n == null) {
                view = PickerView.of(all.service());
                begun = null;
            } else {
                begun = runFor(n, shower(turn));
                run = begun;
            }
        }
        if (begun != null) begun.begin();
        else all.tell(window);
    }

    void choose(String id) {
        SignInRun now;
        Network chosen = null;
        synchronized (this) {
            now = run;
            if (picking && id.startsWith("network:")) {
                chosen = view.choices().stream().filter(c -> c.id().equals(id) && c.enabled()).findFirst()
                        .map(c -> Network.valueOf(id.substring("network:".length()))).orElse(null);
            }
        }
        if (chosen != null) all.show(window, chosen);
        else if (now != null) now.choose(id);
    }

    void submit(Map<String, String> values) {
        SignInRun now = current();
        if (now != null) now.submit(values);
    }

    void useCookieFile(Path file) {
        SignInRun now = current();
        if (now != null) now.useCookieFile(file);
    }

    void captured(Map<String, String> values) {
        SignInRun now = current();
        if (now != null) now.captured(values);
    }

    /** From the picker to the accounts page; from a network's screens to the picker. */
    void back() {
        boolean fromPicker;
        synchronized (this) {
            fromPicker = picking;
        }
        if (fromPicker) all.states().of(window).showSheet(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, null, SignInWindows.ACCOUNTS));
        else all.show(window, null);
    }

    /** The window left the sheet: the run stops and the window is told there's nothing to show. */
    void end() {
        synchronized (this) {
            stop();
            picking = false;
            network = null;
            view = SignIns.View.NONE;
        }
        all.tell(window);
    }

    private synchronized @Nullable SignInRun current() { return run; }

    private void stop() {
        turn++;
        SignInRun was = run;
        run = null;
        if (was != null) was.cancel();
    }

    /** Shows a view of the run started on {@code at}, unless another has started or the window left since. */
    private Consumer<SignIns.View> shower(int at) {
        return v -> {
            synchronized (this) {
                if (turn != at) return;
                view = v;
            }
            all.tell(window);
        };
    }

    /** {@code n}'s way in. */
    private SignInRun runFor(Network n, Consumer<SignIns.View> show) {
        return switch (all.plan(n)) {
            case BRIDGE_API, TELEGRAM_KEYS_FIRST, BOT_COOKIES, BOT_DISCORD, BOT_PLAIN -> preparing(n, show);
        };
    }

    /** A way in still being made ready. */
    private static SignInRun preparing(Network n, Consumer<SignIns.View> show) {
        return new SignInRun() {
            @Override public void begin() {
                show.accept(new SignIns.View(SignIns.Screen.WORKING, I18n.t("login.connectTitle", n.displayName()), I18n.t("common.back"),
                        "", "", List.of(), "", null, List.of(), "", List.of(), I18n.t("accounts.preparing", n.displayName()), true, "", null, null));
            }

            @Override public void cancel() { /* nothing running */ }
        };
    }
}
