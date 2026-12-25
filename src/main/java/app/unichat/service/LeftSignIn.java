package app.unichat.service;

import app.unichat.model.Account;
import app.unichat.model.Message;
import app.unichat.model.Network;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * A sign-in the person left while its secret was on its way (or already sent): the bridge may still sign it in (a
 * Discord token is a command of its own, a cancel can't stop it). If the bridge's first answer since says it signed in,
 * the logins it brought are logged out again; a refusal ends the watch. No window is told either way.
 */
final class LeftSignIn implements ChatService.Listener {
    private final ChatService svc;
    private final Network n;
    private final String chat;
    private final Instant since;
    private final Set<String> before;
    private boolean confirmed;
    private boolean done;

    /** {@code before}: the ids of {@code n}'s logins when the secret went, which stay. */
    LeftSignIn(ChatService svc, Network n, String chat, Instant since, Set<String> before) {
        this.svc = svc;
        this.n = n;
        this.chat = chat;
        this.since = since;
        this.before = Set.copyOf(before);
    }

    /** Watches the bot's answers and the logins until the bridge said what came of it. */
    void watch() {
        svc.addListener(this);
        if (isDone()) { // ended while it was added: its end removed nothing yet
            svc.removeListener(this);
            return;
        }
        messagesChanged(chat);
    }

    @Override
    public void messagesChanged(String chatId) {
        if (!chat.equals(chatId) || isDone()) return;
        for (Message m : svc.messages(chat)) {
            if (m.outgoing() || m.deleted() || m.timestamp().isBefore(since)) continue;
            if (SignInTexts.loggedIn(m.body())) {
                synchronized (this) {
                    confirmed = true;
                }
                undo();
                return;
            }
            if (SignInTexts.failed(m.body())) {
                stop(); // its first answer: nothing came of it
                return;
            }
        }
    }

    @Override
    public void accountsChanged() {
        undo();
    }

    /** Once signed in, logs out what the bridge brought; waits for the logins to show it if they don't yet. */
    private void undo() {
        synchronized (this) {
            if (!confirmed || done) return;
        }
        List<Account> came = svc.accounts().stream().filter(a -> a.network() == n && !before.contains(a.id())).toList();
        if (came.isEmpty() || !stop()) return;
        for (Account a : came) {
            var _ = svc.disconnectAccount(a);
        }
    }

    Network network() { return n; }

    /** Ends the watch, whatever came of it (its deadline, or a new sign-in to the network). */
    void end() {
        var _ = stop();
    }

    /** Ends the watch; false when it already had. */
    private boolean stop() {
        synchronized (this) {
            if (done) return false;
            done = true;
        }
        svc.removeListener(this);
        return true;
    }

    synchronized boolean isDone() { return done; }
}
