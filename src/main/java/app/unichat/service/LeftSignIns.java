package app.unichat.service;

import app.unichat.model.Network;
import app.unichat.support.Later;

import java.time.Instant;
import java.util.Set;

/**
 * The sign-ins the person left with their secret on its way ({@link LeftSignIn}), one list for the core: each is
 * watched until its bridge says what came of it, {@link #WATCH_MS} at most, and a new sign-in to the same network ends
 * them, so the bot's answer to the new one is never taken for theirs.
 */
final class LeftSignIns {
    /** The longest a bridge is waited for: it answers a token or a session in seconds. */
    static final long WATCH_MS = 5 * 60_000L;
    private final Later later;
    /** Each watch going on, with what cancels its deadline. */
    private final java.util.Map<LeftSignIn, Runnable> watching = new java.util.concurrent.ConcurrentHashMap<>();

    LeftSignIns(Later later) {
        this.later = later;
    }

    /** Watches what the bridge makes of the secret sent to {@code chat} at {@code since}, {@code before} the logins then. */
    void watch(ChatService svc, Network n, String chat, Instant since, Set<String> before) {
        LeftSignIn left = new LeftSignIn(svc, n, chat, since, before);
        watching.put(left, later.after(WATCH_MS, () -> end(left)));
        left.watch();
    }

    /** A sign-in to {@code n} begins: what the bot says from now on is its own. */
    void endFor(Network n) {
        for (LeftSignIn l : watching.keySet()) if (l.network() == n) end(l);
    }

    /** The session ended: every watch ends, with its deadline. */
    void stop() {
        for (LeftSignIn l : watching.keySet()) end(l);
    }

    private void end(LeftSignIn l) {
        l.end();
        Runnable deadline = watching.remove(l);
        if (deadline != null) deadline.run();
    }
}
