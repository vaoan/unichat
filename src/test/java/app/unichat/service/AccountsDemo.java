package app.unichat.service;

import app.unichat.model.Account;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The demo with a bridge's access and the accounts the test gives it: two Discord servers (Zeta brought in, Alpha not)
 * unless given others,
 * each server switched and each account disconnected written down; disconnecting goes well unless told to fail.
 */
public class AccountsDemo extends BridgeDemo {
    private final List<String> toggled = new CopyOnWriteArrayList<>();
    private final List<String> disconnected = new CopyOnWriteArrayList<>();
    private volatile CompletableFuture<Void> disconnecting = CompletableFuture.completedFuture(null);
    private volatile List<Account> shown;
    private volatile List<DiscordGuild> guilds = List.of(new DiscordGuild("g1", "Alpha", false), new DiscordGuild("g2", "Zeta", true));

    public AccountsDemo(Account... accounts) { this.shown = List.of(accounts); }

    /** The accounts are {@code accounts} from now, told to the listeners. */
    public void show(Account... accounts) {
        shown = List.of(accounts);
        fireAccounts();
    }

    /** Discord's servers are {@code given} from now. */
    public void guilds(DiscordGuild... given) { guilds = List.of(given); }

    /** Each server switched, as "id=on". */
    public List<String> toggled() { return toggled; }

    /** Each account disconnected, by id. */
    public List<String> disconnected() { return disconnected; }

    /** Disconnecting fails with {@code why} from now. */
    public void disconnectFails(Throwable why) { disconnecting = CompletableFuture.failedFuture(why); }

    @Override public List<Account> accounts() { return shown; }

    @Override public CompletableFuture<List<DiscordGuild>> discordGuilds() {
        return CompletableFuture.completedFuture(guilds);
    }

    @Override public CompletableFuture<Void> setDiscordGuildBridged(String guildId, boolean bridged) {
        toggled.add(guildId + "=" + bridged);
        return CompletableFuture.completedFuture(null);
    }

    @Override public CompletableFuture<Void> disconnectAccount(Account a) {
        disconnected.add(a.id());
        return disconnecting;
    }
}
