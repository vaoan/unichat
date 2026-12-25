package app.unichat.service;

import app.unichat.model.Account;
import app.unichat.model.ConnectionState;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The demo whose connection, accounts and preferences' warning the test tells, each change told to its listeners as a
 * session tells them. It starts connecting, with the demo's accounts and no warning.
 */
public class ToldService extends MockChatService {
    private final List<Listener> heard = new CopyOnWriteArrayList<>();
    private volatile ConnectionState now = ConnectionState.CONNECTING;
    private volatile @Nullable String warning;

    @Override public ConnectionState connectionState() { return now; }

    @Override public @Nullable String preferencesWarning() { return warning; }

    @Override public void addListener(Listener l) {
        super.addListener(l);
        heard.add(l);
    }

    @Override public void removeListener(Listener l) {
        super.removeListener(l);
        heard.remove(l);
    }

    /** How many listen to it now. */
    public int listening() { return heard.size(); }

    /** Who listens to it now, by class: what a failed count names. */
    public List<String> listeners() { return heard.stream().map(l -> l.getClass().getName()).toList(); }

    /** The connection is {@code s} from now; with {@code told}, its listeners hear it. */
    public void connection(ConnectionState s, boolean told) {
        now = s;
        if (told) heard.forEach(l -> l.connectionChanged(s));
    }

    /** What the preferences say about themselves from now (null: nothing). */
    public void warning(@Nullable String said) { warning = said; }

    /** The accounts are {@code accounts} from now, told to the listeners. */
    public void accounts(Account... accounts) {
        synchronized (this.accounts) {
            this.accounts.clear();
            for (Account a : accounts) this.accounts.put(a.id(), a);
        }
        fireAccounts();
    }
}
