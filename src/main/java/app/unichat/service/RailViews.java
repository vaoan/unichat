package app.unichat.service;

import app.unichat.api.ChatList;
import app.unichat.api.ChatList.RailButton;
import app.unichat.api.ChatList.RailButton.Mark;
import app.unichat.api.ChatList.RailView;
import app.unichat.api.CloudSync;
import app.unichat.api.Core;
import app.unichat.api.LoadOlderChats;
import app.unichat.api.MenuItem;
import app.unichat.api.SignIns;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Place;
import app.unichat.api.WindowState.Sheet;
import app.unichat.api.WindowState.View;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * One window's rail, for every window alike ({@link ChatList#rail}): its places, a button per network in use (the
 * account that speaks for it, its unread chats), adding an account and the gear with the cloud's round on it; what each
 * button chosen does, and a network's menu (its accounts, its older chats, another account).
 */
final class RailViews {
    static final String FOLDERS = "view:FOLDERS";
    static final String ARCHIVED = "view:ARCHIVED";
    static final String ADD_ACCOUNT = "addAccount";
    static final String SETTINGS = "settings";
    /** The settings' page the gear opens while files go up. */
    static final String CLOUD_PAGE = "cloud";
    /** The settings' page the gear opens while it says a bridge has a newer release out: where they're listed. */
    static final String NETWORKS_PAGE = "networks";
    private static final String ACCOUNT = "account:";
    private static final String ALL = "all";
    private static final String ANOTHER = "addAnother";
    private static final double NO_RING = -1;

    private final WindowViews views;
    private final String window;

    RailViews(WindowViews views, String window) {
        this.views = views;
        this.window = window;
    }

    private WindowState state() { return views.states().of(window); }

    /** The rail as it is now. */
    RailView view() {
        ChatService svc = views.service();
        Place p = state().place();
        ChatFilter f = ChatFilter.of(p);
        List<Chat> chats = svc.chats();
        boolean folders = p.view() == View.FOLDERS;
        boolean archive = !folders && f.view() == ChatFilter.View.ARCHIVE;
        List<RailButton> places = List.of(
                button(ChatList.RAIL_INBOX, I18n.t("rail.inbox"), null, !folders && !archive && f.network() == null, unread(chats, null), Mark.NONE),
                button(FOLDERS, I18n.t("rail.folders"), null, folders, 0, Mark.NONE));
        List<RailButton> below = List.of(button(ARCHIVED, I18n.t("rail.archived"), null, archive, 0, Mark.NONE));
        return new RailView(places, networks(f, chats, svc.accounts()), below,
                button(ADD_ACCOUNT, I18n.t("rail.addAccounts"), null, false, 0, Mark.NONE), gear());
    }

    /**
     * Only the networks in use: a working account, or Matrix's own chats; a network whose session closed keeps its button
     * (marked) while its chats are there. The account that's worst off speaks for it.
     */
    private static List<RailButton> networks(ChatFilter f, List<Chat> chats, List<Account> accounts) {
        List<RailButton> out = new ArrayList<>();
        for (Network n : Network.values()) {
            Account worst = accounts.stream().filter(a -> a.network() == n).max(Comparator.comparingInt(RailViews::severity)).orElse(null);
            boolean ownChats = chats.stream().anyMatch(c -> c.network() == n && !c.bridgeBot() && !c.space());
            List<Account> working = Accounts.of(accounts, n);
            boolean inUse = n == Network.MATRIX ? ownChats : !working.isEmpty() || (worst != null && ownChats);
            if (!inUse) continue;
            String label = n.displayName() + (working.size() > 1 ? I18n.n("rail.accounts", working.size()) : "") + status(worst);
            out.add(button(ChatList.NETWORK_PREFIX + n.name(), label, n, f.network() == n, unread(chats, n), mark(worst)));
        }
        return List.copyOf(out);
    }

    private static int severity(Account a) {
        return switch (a.status()) {
            case NEEDS_LOGIN -> 4;
            case ERROR -> 3;
            case CONNECTING -> 2;
            case NOT_AVAILABLE -> 1; // over connected: no two states tie, so the order of the accounts never decides
            case CONNECTED -> 0;
        };
    }

    private static String status(@Nullable Account a) {
        return a == null ? "" : switch (a.status()) {
            case CONNECTED -> "";
            case CONNECTING -> I18n.t("rail.status.connecting");
            case NEEDS_LOGIN -> I18n.t("rail.status.needsLogin");
            case ERROR -> I18n.t("rail.status.error");
            case NOT_AVAILABLE -> I18n.t("rail.status.notAvailable");
        };
    }

    private static Mark mark(@Nullable Account a) {
        if (a == null || a.status() == AccountStatus.CONNECTED) return Mark.NONE;
        return a.status() == AccountStatus.NEEDS_LOGIN ? Mark.BROKEN : Mark.RECOVERING;
    }

    /** The unread chats of {@code n} (null: every network) as the inbox counts them. */
    private static long unread(List<Chat> chats, @Nullable Network n) {
        return chats.stream().filter(c -> (n == null || c.network() == n) && UnreadCount.inboxUnread(c)).count();
    }

    private static RailButton button(String id, String label, @Nullable Network n, boolean active, long unread, Mark mark) {
        String a11y = unread > 0 ? label + ", " + I18n.n("rail.unread", unread) : label;
        return new RailButton(id, label, n, active, unread, unread > 0 ? Formats.badge(unread) : "", a11y, mark, NO_RING);
    }

    /**
     * The gear: while files go up, the round on it and what the cloud is doing in its tooltip; while a bridge here has a
     * newer release out, the "!" on it and which bridges, in its tooltip and what a screen reader says.
     */
    private RailButton gear() {
        String name = I18n.t("rail.settings");
        String bridges = BridgeUpdateTexts.gear(Core.bridgeReleases().outdated());
        String badge = bridges.isEmpty() ? "" : BridgeUpdateTexts.MARK;
        CloudSync.Status s = cloudStatus();
        double ring = s == null ? Double.NaN : CloudTexts.ring(s);
        List<String> lines = new ArrayList<>(s == null || Double.isNaN(ring) ? List.of() : CloudTexts.menuLines(s, views.clock().instant()));
        if (!bridges.isEmpty()) lines.add(bridges);
        if (lines.isEmpty()) return new RailButton(SETTINGS, name, null, false, 0, badge, name, Mark.NONE, NO_RING);
        return new RailButton(SETTINGS, String.join("\n", lines), null, false, 0, badge, name + ". " + String.join(". ", lines), Mark.NONE,
                Double.isNaN(ring) ? NO_RING : ring);
    }

    private CloudSync.@Nullable Status cloudStatus() {
        CloudSync cloud = views.cloud();
        return cloud == null ? null : cloud.status();
    }

    /** A rail button chosen; false for an id that's none of the rail's (the list's own, or unknown). */
    boolean choose(String id) {
        WindowState s = state();
        switch (id) {
            case ChatList.RAIL_INBOX -> s.showNetwork(null, null);
            case ARCHIVED -> {
                s.showNetwork(null, null);
                s.show(View.ARCHIVED);
                s.search("");
            }
            case ADD_ACCOUNT -> views.settings(window).show(SignInWindows.ACCOUNTS);
            case SETTINGS -> {
                CloudSync.Status st = cloudStatus();
                boolean up = st != null && !Double.isNaN(CloudTexts.ring(st));
                views.settings(window).show(up ? CLOUD_PAGE : Core.bridgeReleases().outdated().isEmpty() ? "" : NETWORKS_PAGE);
            }
            default -> {
                Network n = network(id);
                if (n == null) return false;
                s.showNetwork(n, null);
            }
        }
        return true;
    }

    /** The network a {@code network:<N>} id names, or null for any other id. */
    static @Nullable Network network(String id) {
        if (!id.startsWith(ChatList.NETWORK_PREFIX)) return null;
        String name = id.substring(ChatList.NETWORK_PREFIX.length());
        return Arrays.stream(Network.values()).filter(n -> n.name().equals(name)).findFirst().orElse(null);
    }

    /** A bridged network's menu: all its accounts, each when it has several, its older chats (with a step), another account. */
    List<MenuItem> menu(Network n) {
        if (!n.isBridged()) return List.of();
        List<MenuItem> out = new ArrayList<>();
        out.add(ChatMenus.plain(ALL, I18n.t("rail.allAccounts", n.displayName()), false));
        List<Account> accounts = Accounts.of(views.service().accounts(), n);
        if (accounts.size() > 1) {
            for (Account a : accounts) out.add(ChatMenus.plain(ACCOUNT + a.id(), ChatMenus.shortName(Accounts.name(a)), false));
        }
        MenuItem older = views.older(window).offer(n);
        if (older != null) out.add(older);
        out.add(ChatMenus.plain(ANOTHER, I18n.t("rail.addAnother", n.displayName()), true));
        return List.copyOf(out);
    }

    /** Item {@code itemId} of {@code n}'s menu, already checked as offered: it moves the window's place. */
    CompletableFuture<Void> act(Network n, String itemId) {
        WindowState s = state();
        if (itemId.startsWith(ACCOUNT)) {
            s.showNetwork(n, itemId.substring(ACCOUNT.length()));
            return CompletableFuture.completedFuture(null);
        }
        switch (itemId) {
            case ALL -> s.showNetwork(n, null);
            case LoadOlderChats.OFFER -> s.showSheet(new Sheet(Sheet.Kind.OLDER_CHATS, n, ""));
            case ANOTHER -> s.showSheet(new Sheet(Sheet.Kind.SETTINGS, n, SignIns.PAGE));
            default -> { return CompletableFuture.failedFuture(new IllegalStateException(I18n.t("menu.gone"))); }
        }
        return CompletableFuture.completedFuture(null);
    }
}
