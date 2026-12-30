package app.unichat.service;

import app.unichat.api.AppUpdates;
import app.unichat.api.Bars;
import app.unichat.api.CloudSync;
import app.unichat.api.Core;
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
    /** Every window's sign-in: a phone-link notice's fix opens this one's at its QR. */
    private final SignInWindows signIns;

    WindowBars(WindowViews views, String window, SignInWindows signIns) {
        this.views = views;
        this.window = window;
        this.signIns = signIns;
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
        List<AccountAlert> out = new java.util.ArrayList<>(AccountAlerts.waitingForThePerson(sharedSignIns()));
        // A network waiting for the person says it once: its own "session closed" line would send them elsewhere.
        out.addAll(AccountAlerts.foot(accountAlerts().stream().filter(a -> out.stream().noneMatch(w -> w.network() == a.network())).toList()));
        // A phone network on another computer and not here, unless dismissed as it is or another line says it already.
        PhoneLinkDismissals dismissed = new PhoneLinkDismissals(Core.preferences());
        List<PhoneLinkAlerts.Missing> phone = phoneLinks().stream()
                .filter(m -> !dismissed.hides(m) && out.stream().noneMatch(a -> a.network() == m.network())).toList();
        out.addAll(PhoneLinkAlerts.foot(phone));
        return out;
    }

    /** Whether {@code n}'s line at the foot now is its phone-link notice: the one line with a cross. */
    private boolean phoneLinkShown(Network n) {
        return alerts().stream().anyMatch(a -> a.network() == n && !a.dismiss().isEmpty());
    }

    /** The phone networks the other computers have and this one doesn't, as the cloud's last round read them. */
    private List<PhoneLinkAlerts.Missing> phoneLinks() {
        CloudSync cloud = views.cloud();
        return cloud == null ? List.of() : PhoneLinkAlerts.missing(cloud.computers(), views.service().accounts());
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
        // The line shown for n decides: a phone network on another computer (the one line with a cross) opens its sign-in at
        // the QR code the phone scans; waiting for a PIN, the accounts page, where it's typed; otherwise its sign-in (waiting
        // for Telegram's two-step password, it opens at that step: SignsInShared.leftAt).
        if (phoneLinkShown(n)) {
            signIns.showAt(window, n, PhoneLinkAlerts.QR_FLOW);
            return;
        }
        boolean pin = sharedSignIns().stream().anyMatch(o -> o.network() == n && o.state() == SignInOutcome.State.NEEDS_PIN);
        String page = pin ? app.unichat.service.pages.Book.ACCOUNTS : app.unichat.api.SignIns.PAGE;
        views.states().of(window).showSheet(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, n, page));
    }

    @Override
    public void dismissAlert(Network n) {
        if (!phoneLinkShown(n)) return; // no cross shown for it
        phoneLinks().stream().filter(m -> m.network() == n).findFirst().ifPresent(m -> {
            new PhoneLinkDismissals(Core.preferences()).dismiss(m);
            views.changes().tell();
        });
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
