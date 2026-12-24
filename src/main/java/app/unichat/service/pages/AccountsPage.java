package app.unichat.service.pages;

import app.unichat.api.CloudSync;
import app.unichat.api.SettingsPages.Option;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.service.Accounts;
import app.unichat.service.BridgeAccess;
import app.unichat.service.Session;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ajustes → Cuentas: what the vault signed in by itself ({@link SharedSignInsGroup}), each account signed in, with its
 * state and what can be done with it (Discord's servers, Telegram's sync, rename, add another, disconnect), what the
 * other computers have and this one doesn't ({@link MissingHereGroup}), then adding one, or recovering from the cloud
 * on a computer with no account yet. Adding opens the sign-in ({@code Sheet(SETTINGS, network,
 * "addAccount")}), which is the window's until the core's sign-in arrives.
 */
final class AccountsPage implements PageMaker {
    static final String ADD = "addAccount";
    /** Telegram's accounts going through their chats again: one at a time, in every window. */
    private final Set<String> syncing = ConcurrentHashMap.newKeySet();
    private final SharedSignInsGroup signIns = new SharedSignInsGroup();

    @Override public String id() { return "accounts"; }

    @Override public String titleKey() { return "settings.nav.accounts"; }

    @Override public boolean listed() { return true; }

    /** What's missing here changes with the other computers' files, which a round brings. */
    @Override public boolean followsCloud() { return true; }

    @Override public void left(String window) { signIns.forget(window); }

    @Override
    public Drawn draw(Context c) {
        List<Account> accounts = c.svc().accounts().stream().filter(a -> a.status() != AccountStatus.NEEDS_LOGIN)
                .sorted(Comparator.comparing(Account::network).thenComparing(Accounts::name)).toList();
        Form f = new Form(id(), I18n.t("accounts.title"));
        signIns.add(f, c); // what signed in by itself from the vault, and what couldn't, above the accounts
        f.group(I18n.n("accounts.count", accounts.size()));
        if (accounts.isEmpty()) f.text("accounts.empty", I18n.t("accounts.empty"), "", Tone.HELP);
        for (Account a : accounts) account(f, c, a);
        Session s = c.session();
        CloudSync cloud = s == null ? null : s.cloud();
        if (cloud != null) MissingHereGroup.add(f, c, id(), cloud); // what the other computers have and this one doesn't
        f.group("");
        f.button("accounts.add", I18n.t("accounts.add"), Tone.PRIMARY, () -> adding(c, null));
        if (accounts.isEmpty() && RecoverPage.offered(c.svc(), s)) {
            f.button("accounts.recover", I18n.t("recover.button"), Tone.PLAIN, () -> {
                c.place().showSheet(new Sheet(Sheet.Kind.SETTINGS, null, RecoverPage.ID));
                return CompletableFuture.completedFuture("");
            });
        }
        return f.done();
    }

    private void account(Form f, Context c, Account a) {
        String key = "account." + a.id();
        String name = Accounts.name(a);
        String network = a.network().displayName();
        f.text(key + ".name", name, name.equals(a.label()) ? network : network + " · " + a.label(), Tone.PLAIN);
        f.text(key + ".status", status(a.status()), "", tone(a.status())).a11y(name + ", " + network + ", " + status(a.status()));
        BridgeAccess bridge = c.svc().bridgeAccess();
        if (a.network() == Network.DISCORD && bridge != null) {
            f.button(key + ".servers", I18n.t("accounts.servers"), Tone.PLAIN, () -> {
                c.steps().begin(id(), new DiscordServersStep(id(), bridge, c));
                return CompletableFuture.completedFuture("");
            }).a11y(I18n.t("accounts.serversA11y"));
        }
        if (a.network() == Network.TELEGRAM && a.status() == AccountStatus.CONNECTED) {
            f.button(key + ".sync", I18n.t("accounts.syncChats"), Tone.PLAIN, () -> sync(c, a)).a11y(I18n.t("accounts.syncChatsA11y"));
            if (syncing.contains(a.id())) f.disabled();
        }
        f.menu(key + ".menu", I18n.t("accounts.options"), List.of(
                new Option("rename", I18n.t("accounts.rename"), I18n.t("accounts.rename"), ""),
                new Option("addAnother", I18n.t("accounts.addAnotherOf", network), I18n.t("accounts.addAnotherOf", network), ""),
                new Option("disconnect", I18n.t("accounts.disconnectMenu"), I18n.t("accounts.disconnectMenu"), "")),
                option -> chosen(c, a, option)).a11y(I18n.t("accounts.optionsA11y", name));
    }

    private CompletableFuture<String> chosen(Context c, Account a, String option) {
        switch (option) {
            case "rename" -> c.steps().begin(id(), new RenameStep(id(), a));
            case "disconnect" -> c.steps().begin(id(), new DisconnectStep(id(), a));
            default -> { return adding(c, a.network()); }
        }
        return CompletableFuture.completedFuture("");
    }

    /** Signing in to {@code network} (any, when null): the window shows its sign-in. */
    private static CompletableFuture<String> adding(Context c, @Nullable Network network) {
        c.place().showSheet(new Sheet(Sheet.Kind.SETTINGS, network, ADD));
        return CompletableFuture.completedFuture("");
    }

    private CompletableFuture<String> sync(Context c, Account a) {
        if (!syncing.add(a.id())) return CompletableFuture.completedFuture("");
        c.toast().accept(I18n.t("accounts.syncing"));
        return c.svc().syncChats(Network.TELEGRAM).handle((r, err) -> {
            syncing.remove(a.id());
            c.toast().accept(I18n.t(err == null ? "accounts.synced" : "accounts.syncFailed"));
            c.changed().run();
            return "";
        });
    }

    /** The account's state in words, as its pill always said it. */
    static String status(AccountStatus s) {
        return I18n.t(switch (s) {
            case CONNECTED -> "accounts.status.connected";
            case CONNECTING -> "accounts.status.connecting";
            case NEEDS_LOGIN -> "accounts.status.needsLogin";
            case ERROR -> "accounts.status.error";
            case NOT_AVAILABLE -> "accounts.status.unavailable";
        });
    }

    private static Tone tone(AccountStatus s) {
        return switch (s) {
            case CONNECTED -> Tone.OK;
            case CONNECTING, NOT_AVAILABLE, NEEDS_LOGIN -> Tone.WARNING;
            case ERROR -> Tone.ERROR;
        };
    }
}
