package app.unichat.service;

import app.unichat.api.AppUpdates;
import app.unichat.api.Bars;
import app.unichat.api.Release;
import app.unichat.api.WindowState;
import app.unichat.model.Chat;
import app.unichat.model.ConnectionState;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import app.unichat.support.Storage;
import org.jspecify.annotations.Nullable;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** One window's {@link Bars}: what every window is told about the session, the disk and updates, and its own toasts. */
final class WindowBars implements Bars {
    private final WindowViews views;
    private final String window;

    WindowBars(WindowViews views, String window) {
        this.views = views;
        this.window = window;
    }

    /**
     * Chats are up to date only when both the server and every network are: until then the banner says what's behind. A
     * full disk first: with it nothing new arrives while the server and bridges still answer, so nothing else says so.
     */
    @Override
    public @Nullable Banner banner() {
        ConnectionState s = views.service().connectionState();
        Storage disk = views.disk();
        String storage = s == ConnectionState.LOGGED_OUT ? null
                : AccountAlerts.storageLine(disk.serverStopped(), disk.low(), disk.free(), !disk.failing().isEmpty());
        if (storage != null) return new Banner(storage, true);
        String text = switch (s) {
            case CONNECTING -> I18n.t("main.connecting");
            case SYNCING -> I18n.t("main.syncing");
            case OFFLINE -> I18n.t("main.offline");
            case LOGGED_OUT -> I18n.t("main.loggedOut");
            case ONLINE -> AccountAlerts.syncingLine(accountAlerts()); // reconnecting is said here; the foot keeps what needs a hand
        };
        return text == null ? null : new Banner(text, s == ConnectionState.OFFLINE || s == ConnectionState.LOGGED_OUT);
    }

    @Override
    public List<AccountAlert> alerts() {
        List<AccountAlert> out = new java.util.ArrayList<>(AccountAlerts.waitingForPin(sharedSignIns()));
        out.addAll(AccountAlerts.foot(accountAlerts()));
        return out;
    }

    /** The latest outcome of each account signed in from the vault; none without a bridge service. */
    private List<SignInOutcome> sharedSignIns() {
        BridgeAccess b = views.service().bridgeAccess();
        return b == null ? List.of() : b.sharedSignIns();
    }

    private List<AccountAlerts.Alert> accountAlerts() {
        ChatService svc = views.service();
        Set<Network> inUse = EnumSet.noneOf(Network.class);
        for (Chat c : svc.chats()) if (!c.bridgeBot() && !c.space()) inUse.add(c.network());
        return AccountAlerts.of(svc.accounts(), inUse);
    }

    @Override
    public @Nullable UpdateLine update() {
        Release r = views.updates().pending();
        if (r == null) return null;
        return new UpdateLine(I18n.t("update.available", r.shown()), I18n.t("update.download"), I18n.t("update.downloadA11y", r.shown()),
                I18n.t("update.dismiss", r.shown()), r.url());
    }

    @Override
    public List<TaskLine> tasks() {
        return views.changes().tasks().lines();
    }

    @Override
    public java.util.concurrent.CompletableFuture<Void> actOnTask(String taskId, String actionId) {
        return views.changes().tasks().act(taskId, actionId);
    }

    @Override
    public void dismissUpdate() {
        AppUpdates u = views.updates();
        Release r = u.pending();
        if (r != null) u.dismiss(r);
    }

    @Override
    public void fixAlert(Network n) {
        // Waiting for a PIN: the accounts page, where it's typed; otherwise a new sign-in.
        boolean pin = sharedSignIns().stream().anyMatch(o -> o.network() == n && o.state() == SignInOutcome.State.NEEDS_PIN);
        String page = pin ? app.unichat.service.pages.Book.ACCOUNTS : app.unichat.api.SignIns.PAGE;
        views.states().of(window).showSheet(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, n, page));
    }

    @Override
    public void onChanged(@Nullable Runnable listener) {
        views.changes().listen(window, listener);
    }

    @Override
    public void onToast(@Nullable Consumer<Toast> listener) {
        views.toasts().listen(window, listener);
    }
}
