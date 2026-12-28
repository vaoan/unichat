package app.unichat.service;

import app.unichat.api.Timeline.Quoted;
import app.unichat.model.Message;
import app.unichat.support.BoundedMap;
import org.jspecify.annotations.Nullable;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * The messages replies answer that aren't loaded (far back in a big chat), for one window's rows: asked for on their own
 * ({@link ChatService#message}), the window told once one comes ({@code changed}, with its chat) so it asks its rows again.
 * One that couldn't be had isn't asked again until its chat is opened again: each answer redraws the rows, which would
 * ask again at once.
 */
final class FarReplies {
    private final ChatService svc;
    private final Consumer<String> changed;
    /** The ones asked for and not answered yet, each told once, by chat and id. Guarded by this. */
    private final Set<String> waiting = new HashSet<>();
    /** The ones that couldn't be had, by chat and id. Guarded by this. */
    private final Map<String, Boolean> missing = BoundedMap.byUse(500);

    FarReplies(ChatService svc, Consumer<String> changed) {
        this.svc = svc;
        this.changed = changed;
    }

    /** What's known now of message {@code messageId} of chat {@code chatId}: fetched, still coming, or not had. */
    ThreadRows.Far of(String chatId, String messageId) {
        String key = chatId + "\n" + messageId;
        synchronized (this) {
            if (missing.containsKey(key)) return ThreadRows.Far.NOT_LOADED;
        }
        CompletableFuture<@Nullable Message> asked = svc.message(chatId, messageId);
        if (asked.isDone()) {
            @Nullable Message m = asked.isCompletedExceptionally() ? null : asked.join();
            if (m != null) return new ThreadRows.Far(Quoted.FETCHED, m);
            synchronized (this) {
                missing.put(key, true);
            }
            return ThreadRows.Far.NOT_LOADED;
        }
        boolean first;
        synchronized (this) {
            first = waiting.add(key);
        }
        if (first) {
            var _ = asked.whenComplete((m, err) -> {
                synchronized (this) {
                    if (m == null) missing.put(key, true);
                    waiting.remove(key);
                }
                changed.accept(chatId);
            });
        }
        return ThreadRows.Far.LOADING;
    }

    /** Chat {@code chatId} was opened again: what wasn't had there is asked again. */
    synchronized void opened(String chatId) {
        String prefix = chatId + "\n";
        missing.keySet().removeIf(k -> k.startsWith(prefix));
    }
}
