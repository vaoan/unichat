package app.unichat.service;

import app.unichat.api.ChatList;
import app.unichat.api.WindowState;
import app.unichat.model.ConnectionState;
import app.unichat.support.Later;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Tells every window listening that its chat list changed: the session's chats or accounts (many changes in a row once
 * per {@link #GAP_MS}: a busy account changes chats many times a second) and the servers' offers and names, at once
 * when the window itself moved. It follows the session and the places only while a window listens, and so do the
 * {@link WindowFollower}s it tells of each window that starts or stops listening: the windows listening are the
 * session's windows.
 */
final class ListChanges {
    /** Changes of the session closer than this are told once. */
    static final long GAP_MS = 250;

    private final Map<String, Runnable> listening = new ConcurrentHashMap<>();
    private final ChatService svc;
    private final WindowStates states;
    private final Later later;
    private final List<WindowFollower> followers;
    private boolean following;
    /**
     * What each window was last answered (its list and its rail), so a change that leaves them as they were isn't told:
     * a busy account's every sync (someone typing in a server, a receipt) told each window, which asked for its whole
     * list and rail again and drew them as they were, several times a second.
     */
    private final Map<String, Drawn> answered = new ConcurrentHashMap<>();

    /** A window's list and rail as answered; either may not be asked yet. */
    private record Drawn(ChatList.@Nullable ChatListView list, ChatList.@Nullable RailView rail) {}

    /** The coalesced tell on its way, if any. */
    private @Nullable Runnable waiting;

    private boolean stopped;

    private final ChatService.Listener onSession = new ChatService.Listener() {
        @Override public void chatsChanged() { soon(); }

        @Override public void accountsChanged() { soon(); }

        @Override public void connectionChanged(ConnectionState state) { soon(); }
    };
    @SuppressWarnings("UnnecessaryLambda") // one instance: removePlaceListener takes away what addPlaceListener added
    private final BiConsumer<String, WindowState.Place> onPlace = (window, place) -> {
        Runnable l = listening.get(window);
        if (l != null) l.run();
    };

    ListChanges(ChatService svc, WindowStates states, Later later, List<WindowFollower> followers) {
        this.svc = svc;
        this.states = states;
        this.later = later;
        this.followers = List.copyOf(followers);
    }

    /** {@code window} hears each change with {@code l} from now, or nothing more with null. */
    synchronized void listen(String window, @Nullable Runnable l) {
        if (stopped) return; // a stopped thing refuses what comes after: its session ended
        answered.remove(window); // a window starting (or stopping) to listen is told the next change, whatever it holds
        boolean was = l == null ? listening.remove(window) != null : listening.put(window, l) != null;
        if (was != (l != null)) for (WindowFollower f : followers) f.listening(window, l != null);
        if (listening.isEmpty()) unfollow();
        else if (!following) {
            following = true;
            svc.addListener(onSession);
            states.addPlaceListener(onPlace);
        }
    }

    /** {@code window} was answered {@code list}. */
    void answered(String window, ChatList.ChatListView list) {
        answered.compute(window, (w, d) -> new Drawn(list, d == null ? null : d.rail()));
    }

    /** {@code window} was answered {@code rail}. */
    void answered(String window, ChatList.RailView rail) {
        answered.compute(window, (w, d) -> new Drawn(d == null ? null : d.list(), rail));
    }

    /** Whether {@code window} was answered anything else than {@code list} and {@code rail}, as they are now. */
    boolean differs(String window, ChatList.ChatListView list, ChatList.RailView rail) {
        return !new Drawn(list, rail).equals(answered.get(window));
    }

    /** No window hears anything more, nor will. */
    synchronized void stop() {
        stopped = true;
        listening.clear();
        answered.clear();
        unfollow();
        followers.forEach(WindowFollower::stop);
    }

    /** Something every list shows changed: told within {@link #GAP_MS}, once however many come meanwhile. */
    synchronized void soon() {
        if (waiting != null || listening.isEmpty()) return;
        waiting = later.after(GAP_MS, this::tellAll);
    }

    private void tellAll() {
        List<Runnable> now;
        synchronized (this) {
            waiting = null;
            now = List.copyOf(listening.values());
        }
        now.forEach(Runnable::run);
    }

    private void unfollow() {
        if (!following) return;
        following = false;
        svc.removeListener(onSession);
        states.removePlaceListener(onPlace);
        Runnable w = waiting;
        waiting = null;
        if (w != null) w.run();
    }
}
