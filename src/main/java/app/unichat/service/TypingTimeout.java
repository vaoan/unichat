package app.unichat.service;

import app.unichat.model.Chat;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * "Typing…" ends when the server says so, and some never do: a bridge's typing with no timeout, or a timeout the
 * server lets pass without telling, left a contact typing for a day. Typing not heard again within {@link #LASTS} goes.
 * The chats know who types; when it was last heard is this one's.
 */
public final class TypingTimeout {
    /** How long "typing…" stays without being heard again: clients say it again well within this while they type. */
    public static final Duration LASTS = Duration.ofSeconds(30);

    private final Map<String, Instant> heard = new ConcurrentHashMap<>();

    /** The server said who types in {@code chatIds} at {@code at}. */
    public void heard(Collection<String> chatIds, Instant at) {
        for (String id : chatIds) heard.put(id, at);
    }

    /** Ends the typing in {@code chats} not heard again within {@link #LASTS} of {@code now}; whether any ended. */
    public boolean expire(Collection<Chat> chats, Instant now) {
        boolean any = false;
        for (Chat c : chats) {
            if (c.typing().isEmpty()) {
                heard.remove(c.id());
                continue;
            }
            Instant at = heard.computeIfAbsent(c.id(), id -> now); // typing whose hearing wasn't told: from now
            if (!now.isBefore(at.plus(LASTS))) {
                c.setTyping(Set.of());
                heard.remove(c.id());
                any = true;
            }
        }
        return any;
    }
}
