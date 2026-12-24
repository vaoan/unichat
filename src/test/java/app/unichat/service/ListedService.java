package app.unichat.service;

import app.unichat.model.Account;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The demo with only the chats, accounts and servers to add that a test gives it, at once, each change told to its
 * listeners; with a bridge's access only while {@link #bridged}.
 */
public class ListedService extends BridgeDemo {
    private final Map<Network, List<GroupOffer>> offered = new ConcurrentHashMap<>();
    private volatile boolean bridged;

    public ListedService() {
        chats.clear();
        synchronized (accounts) {
            accounts.clear();
        }
    }

    /** {@code c} is one of its chats from now, told. */
    public void put(Chat... c) {
        for (Chat each : c) chats.put(each.id(), each);
        fireChats();
    }

    /** The accounts are {@code a} from now, told. */
    public void setAccounts(Account... a) {
        synchronized (accounts) {
            accounts.clear();
            for (Account each : a) accounts.put(each.id(), each);
        }
        fireAccounts();
    }

    /** The servers of {@code n} you could add are {@code o} from now. */
    public void offer(Network n, GroupOffer... o) { offered.put(n, List.of(o)); }

    /** Whether it has a bridge's access from now. */
    public void bridged(boolean b) { bridged = b; }

    /** Everything changed, said once. */
    public void told() { fireChats(); }

    @Override public CompletableFuture<List<GroupOffer>> groupOffers(Network network) {
        return CompletableFuture.completedFuture(offered.getOrDefault(network, List.of()));
    }

    @Override public CompletableFuture<Map<String, String>> spaceNames(String spaceId) {
        return CompletableFuture.completedFuture(Map.of());
    }

    @Override public @Nullable BridgeAccess bridgeAccess() { return bridged ? this : null; }

    /** A cloud signed in, for "Recover from cloud" to be offered: nothing asks anything of it. */
    public static app.unichat.api.CloudSync aCloud() {
        return (app.unichat.api.CloudSync) java.lang.reflect.Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(),
                new Class<?>[] {app.unichat.api.CloudSync.class}, (p, m, a) -> { throw new UnsupportedOperationException(m.getName()); });
    }

    /** A chat of {@code n} called {@code title}, last active {@code at}. */
    public static Chat chat(String id, Network n, String title, Instant at) {
        Chat c = new Chat(id);
        c.setNetwork(n);
        c.setTitle(title);
        c.setLastActivity(at);
        return c;
    }
}
