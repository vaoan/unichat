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
import java.util.function.BooleanSupplier;

/**
 * Tells every window listening that its chat list changed: the session's chats or accounts (many changes in a row once
 * per {@link #GAP_MS}: a busy account changes chats many times a second) and the servers' offers and names, at once
 * when the window itself moved (always: the window draws its place, a sheet among it, from the tell); a session's
 * change only to a window whose list or rail would read otherwise than it was answered. It follows the session and the places only while a window listens, and so do the
 * {@link WindowFollower}s it tells of each window that starts or stops listening: the windows listening are the
 * session's windows.
 */
final class ListChanges {
    /** Changes of the session closer than this are told once. */
    static final long GAP_MS = 250;

    private final Map<String, Listening> listening = new ConcurrentHashMap<>();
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
    /** The windows told since they last asked for their list: told again at each change, nothing built to see. */
    private final java.util.Set<String> unasked = ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.atomic.AtomicInteger looks = new java.util.concurrent.atomic.AtomicInteger();

    /** A window's listener, and whether a session's change would draw its list or rail otherwise than answered. */
    private record Listening(Runnable told, BooleanSupplier drawsOtherwise) {}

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
    /** One instance: removePlaceListener takes away what addPlaceListener added. Holds this weakly (the places are every session's). */
    private final BiConsumer<String, WindowState.Place> onPlace;

    ListChanges(ChatService svc, WindowStates states, Later later, List<WindowFollower> followers) {
        this.svc = svc;
        this.states = states;
        this.later = later;
        this.followers = List.copyOf(followers);
        this.onPlace = app.unichat.support.WeakListener.<ListChanges, String, WindowState.Place>two(this, (c, window, place) -> c.moved(window),
                states::removePlaceListener);
    }

    /** {@code window} moved: told whatever the list reads, as the window draws its place from it. */
    private void moved(String window) {
        Listening l = listening.get(window);
        if (l != null) l.told().run();
    }

    /**
     * {@code window} hears each of its moves with {@code l} from now, and each change of the session while
     * {@code drawsOtherwise} says it would draw otherwise; or nothing more with null.
     */
    synchronized void listen(String window, @Nullable Runnable l, BooleanSupplier drawsOtherwise) {
        if (stopped) return; // a stopped thing refuses what comes after: its session ended
        answered.remove(window); // a window starting (or stopping) to listen is told the next change, whatever it holds
        unasked.remove(window);
        boolean was = l == null ? listening.remove(window) != null : listening.put(window, new Listening(l, drawsOtherwise)) != null;
        if (was != (l != null)) for (WindowFollower f : followers) f.listening(window, l != null);
        if (listening.isEmpty()) unfollow();
        else if (!following) {
            following = true;
            svc.addListener(onSession);
            states.addPlaceListener(onPlace);
        }
    }

    /**
     * {@code window} is being answered its list ({@code list}) or rail: until it is, any change is told, since what it
     * gets may be older than the change.
     */
    synchronized void asking(String window, boolean list) {
        answered.computeIfPresent(window, (w, d) -> list ? new Drawn(null, d.rail()) : new Drawn(d.list(), null));
    }

    /** {@code window} was answered {@code list}; kept only while it listens (nothing else compares with it). */
    synchronized void answered(String window, ChatList.ChatListView list) {
        if (!listening.containsKey(window)) return;
        answered.compute(window, (w, d) -> new Drawn(list, d == null ? null : d.rail()));
        unasked.remove(window);
    }

    /** {@code window} was answered {@code rail}; kept only while it listens. */
    synchronized void answered(String window, ChatList.RailView rail) {
        if (!listening.containsKey(window)) return;
        answered.compute(window, (w, d) -> new Drawn(d == null ? null : d.list(), rail));
    }

    /** Whether any window listens. */
    boolean listened() { return !listening.isEmpty(); }

    /** Whether {@code window} was answered anything else than {@code list} and {@code rail}, as they are now. */
    boolean differs(String window, ChatList.ChatListView list, ChatList.RailView rail) {
        return !new Drawn(list, rail).equals(answered.get(window));
    }

    /** How many times a change was looked at for a window (its list and rail built to compare): a test's count. */
    int looks() { return looks.get(); }

    /** How many windows something is kept for (what they were answered, that they were told): a test's count. */
    int kept() {
        java.util.Set<String> all = new java.util.HashSet<>(answered.keySet());
        all.addAll(unasked);
        return all.size();
    }

    /** No window hears anything more, nor will. */
    synchronized void stop() {
        stopped = true;
        listening.clear();
        answered.clear();
        unasked.clear();
        unfollow();
        followers.forEach(WindowFollower::stop);
    }

    /** Something every list shows changed: told within {@link #GAP_MS}, once however many come meanwhile. */
    synchronized void soon() {
        if (waiting != null || listening.isEmpty()) return;
        waiting = later.after(GAP_MS, this::tellAll);
    }

    private void tellAll() {
        List<Map.Entry<String, Listening>> now;
        synchronized (this) {
            waiting = null;
            now = List.copyOf(listening.entrySet());
        }
        now.forEach(e -> changed(e.getKey(), e.getValue()));
    }

    /**
     * A session's change, for one window: told if it would draw otherwise than it was answered, or at once if it was told
     * and hasn't asked since (a window hidden in the tray asks nothing; building its list at each change cost the core).
     */
    private void changed(String window, Listening l) {
        if (!unasked.contains(window)) {
            looks.incrementAndGet();
            if (!l.drawsOtherwise().getAsBoolean()) return;
            synchronized (this) {
                if (listening.get(window) != l) return; // it stopped listening while it was looked at
                unasked.add(window);
            }
        }
        if (listening.get(window) == l) l.told().run();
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
