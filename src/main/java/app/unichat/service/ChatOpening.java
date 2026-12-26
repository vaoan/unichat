package app.unichat.service;

import app.unichat.api.ChatList;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Place;
import app.unichat.api.WindowState.View;
import app.unichat.model.Chat;
import app.unichat.support.I18n;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What opening does in a window, for every window alike: a row of its list ({@link #open}), or a chat from outside it
 * (a notice, the core bringing the window, a new chat's room: {@link #openChat}). A chat the session doesn't have yet
 * opens when it arrives, as long as the window waits for it; the window draws the place that results.
 */
final class ChatOpening {
    /** How long a chat opened from outside is waited for before the window is told it's slow. */
    static final long WAIT_MS = 20_000;

    /**
     * A chat a window waits for: it opens from outside ({@code outside}) or as its list's row, and the window is told
     * {@code slow} if it hasn't come when the wait ends ({@code cancel} ends the wait before).
     */
    private record Waiting(String chatId, boolean outside, boolean join, String slow, Runnable cancel) {}

    private final WindowViews views;
    private final Map<String, Waiting> waiting = new ConcurrentHashMap<>();
    private final ChatService.Listener onChats = new ChatService.Listener() {
        @Override public void chatsChanged() { arrivals(); }
    };
    private boolean following;
    /** The session ended: nothing is waited for from now on. */
    private boolean stopped;

    ChatOpening(WindowViews views) {
        this.views = views;
    }

    private WindowState state(String window) { return views.states().of(window); }

    /** Row {@code rowId} of {@code window}'s list, opened: what it is decides what opening does. */
    void open(String window, String rowId) {
        ChatService svc = views.service();
        if (rowId.startsWith(SpaceOffers.OFFER_PREFIX)) {
            views.offers().add(window, rowId.substring(SpaceOffers.OFFER_PREFIX.length()));
        } else if (rowId.startsWith(ChatList.FOLDER_PREFIX)) {
            String id = rowId.substring(ChatList.FOLDER_PREFIX.length());
            if (svc.folders().stream().noneMatch(f -> f.id().equals(id))) return; // no such folder: nothing opens
            drop(window);
            state(window).openFolder(id);
        } else {
            Chat c = svc.chat(rowId);
            String toJoin = c == null ? views.offers().names().get(rowId) : null;
            if (toJoin != null) views.joins().join(window, rowId, toJoin);
            else if (c != null && c.space()) openServer(window, c);
            else if (c != null) {
                drop(window);
                show(window, c, false);
            }
        }
    }

    /** Chat {@code chatId} opened from outside the list: here now, or once it arrives within {@link #WAIT_MS}. */
    void openChat(String window, String chatId) {
        Chat c = views.service().chat(chatId);
        if (c != null) {
            drop(window);
            show(window, c, true);
        } else {
            // Waiting before it's said; a session ended waits for nothing, and says nothing.
            if (await(window, chatId, WAIT_MS, I18n.t("main.chatSlow"), true, false)) views.toasts().tell(window, I18n.t("main.openingChat"));
        }
        System.err.println("Opened from outside: " + outcome(window, chatId)); // which kind and where, never the chat
    }

    private void openServer(String window, Chat server) {
        drop(window);
        views.offers().opened(server.id());
        state(window).openSpace(server.id());
    }

    /**
     * Shows {@code c} in {@code window}: from outside, a channel inside its server and the list as it is; from the list, an
     * archived chat in the archive, unless a search or the folders show it where it is. The chat already open is read again
     * (the place doesn't move, so {@link Reading} hears nothing). What the window waited for is the caller's to drop: one
     * that arrived leaves a newer wait in place.
     */
    private void show(String window, Chat c, boolean outside) {
        WindowState s = state(window);
        Place p = s.place();
        if (c.id().equals(p.chatId()) && c.isUnread()) views.service().markRead(c.id());
        if (outside) {
            Chat server = SpaceTree.serverOf(c, views.service().chats());
            if (server != null) s.openSpace(server.id());
        } else if (c.archived() && p.view() != View.ARCHIVED && p.view() != View.FOLDERS && !ChatFilter.of(p).searching()) {
            s.show(View.ARCHIVED);
        }
        s.open(c.id());
    }

    /**
     * {@code window} waits {@code ms} for {@code chatId} to arrive and opens it then (from outside, or as its row), else
     * says {@code slow}. A newer open in the window takes the place of the one waiting. {@code join}: a channel being
     * joined, which a server's row isn't yet. False when the session has ended, which waits for nothing.
     */
    boolean await(String window, String chatId, long ms, String slow, boolean outside, boolean join) {
        if (!register(window, chatId, ms, slow, outside, join, false)) return false;
        followIfWaiting();
        arrivals(); // it may have come meanwhile
        return true;
    }

    /**
     * {@code window} joins {@code chatId}: waited for as {@link #await} does, unless it's joining another already
     * (checked and registered in one step: two clicks at once join once). False when refused.
     */
    boolean startJoin(String window, String chatId, long ms, String slow) {
        if (!register(window, chatId, ms, slow, false, true, true)) return false;
        followIfWaiting();
        arrivals();
        return true;
    }

    private synchronized boolean register(String window, String chatId, long ms, String slow, boolean outside, boolean join,
            boolean unlessJoining) {
        if (stopped || (unlessJoining && joining(window))) return false;
        Runnable[] cancel = new Runnable[1];
        Waiting w = new Waiting(chatId, outside, join, slow, () -> cancel[0].run()); // NOPMD: LambdaCanBeMethodReference, cancel[0] is set below
        cancel[0] = views.later().after(ms, () -> {
            if (waiting.remove(window, w)) views.toasts().tell(window, slow);
            followIfWaiting();
        });
        Waiting before = waiting.put(window, w);
        if (before != null) before.cancel().run();
        return true;
    }

    /** Whether {@code window} waits for a channel it's joining. */
    private boolean joining(String window) {
        Waiting w = waiting.get(window);
        return w != null && w.join();
    }

    /** {@code window} no longer waits for {@code chatId} (its join was refused). */
    void dropWaiting(String window, String chatId) {
        Waiting w = waiting.get(window);
        if (w != null && w.chatId().equals(chatId) && waiting.remove(window, w)) w.cancel().run();
        followIfWaiting();
    }

    /** {@code window} moved on: what it waited for is dropped, never opened by surprise. */
    private void drop(String window) {
        Waiting w = waiting.remove(window);
        if (w != null) w.cancel().run();
        followIfWaiting();
    }

    /** The chats changed: what a window waits for and has come opens. */
    private void arrivals() {
        for (Map.Entry<String, Waiting> e : List.copyOf(waiting.entrySet())) {
            Waiting w = e.getValue();
            Chat c = views.service().chat(w.chatId());
            if (c == null || (w.join() && c.space())) continue;
            if (!waiting.remove(e.getKey(), w)) continue;
            w.cancel().run(); // its "slow" timer ends with it
            show(e.getKey(), c, w.outside());
        }
        followIfWaiting();
    }

    /** Hears the session's chats only while some window waits. */
    private synchronized void followIfWaiting() {
        boolean now = !waiting.isEmpty();
        if (now == following) return;
        following = now;
        if (now) views.service().addListener(onChats);
        else views.service().removeListener(onChats);
    }

    /** Nothing is waited for any more (the session ended), nor will be. */
    void stop() {
        synchronized (this) {
            stopped = true;
        }
        for (String window : List.copyOf(waiting.keySet())) drop(window);
    }

    /** What opening {@code chatId} from outside led to, for the log: the kind of chat, and what {@code window} has open now. */
    private String outcome(String window, String chatId) {
        ChatService svc = views.service();
        Chat c = svc.chat(chatId);
        if (c == null) return "a chat not loaded yet (waiting for it)";
        Chat server = SpaceTree.serverOf(c, svc.chats());
        String open = state(window).place().chatId();
        return c.network() + (c.space() ? " server" : server != null ? " channel of a server" : " chat")
                + (c.archived() ? ", archived" : "") + (server != null && server.archived() ? ", its server archived" : "")
                + "; " + (chatId.equals(open) ? "opened" : open == null ? "nothing open" : "another chat open");
    }
}
