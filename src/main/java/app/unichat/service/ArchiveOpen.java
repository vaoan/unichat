package app.unichat.service;

import app.unichat.api.WindowState.Place;
import app.unichat.api.WindowState.View;
import app.unichat.model.Chat;
import app.unichat.support.Later;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The archive is awake ({@link ArchiveWaking#setArchiveOpen}) while some window of the session that's there shows it,
 * and rests once none does, its process ended included. What's opened is told too: the chat shown never rests
 * ({@link ArchiveWaking#setOpenChat}), and an archived server or chat opened in the archive comes back
 * ({@link ArchiveWaking#archivedChatOpened}).
 */
final class ArchiveOpen implements WindowFollower {
    /**
     * Out of the archive this long before it rests: a move in two steps (a network chosen in the archive is the network,
     * then the archive again) never rests it between, which would wake it all again.
     */
    static final long SETTLE_MS = 1000;

    private final ChatService svc;
    private final WindowStates states;
    private final Later later;
    /** The windows listening, each with its place as last heard. */
    private final Map<String, Place> shown = new ConcurrentHashMap<>();
    /** One instance: removePlaceListener takes away what addPlaceListener added. Holds this weakly (the places are every session's). */
    private final BiConsumer<String, Place> onPlace;
    /** The same for the windows going. */
    private final Consumer<String> onGone;
    private boolean following;
    private boolean awake;
    /** The rest on its way, if any. */
    private @Nullable Runnable resting;

    ArchiveOpen(ChatService svc, WindowStates states, Later later) {
        this.svc = svc;
        this.states = states;
        this.later = later;
        this.onPlace = app.unichat.support.WeakListener.two(this, ArchiveOpen::placed, states::removePlaceListener);
        this.onGone = app.unichat.support.WeakListener.one(this, (a, window) -> a.settle(), states::removeGoneListener);
    }

    @Override
    public synchronized void listening(String window, boolean on) {
        if (on) shown.put(window, states.of(window).place());
        else shown.remove(window);
        boolean now = !shown.isEmpty();
        if (now != following) {
            following = now;
            if (now) {
                states.addPlaceListener(onPlace);
                states.addGoneListener(onGone);
            } else {
                states.removePlaceListener(onPlace);
                states.removeGoneListener(onGone);
            }
        }
        settle();
    }

    @Override
    public synchronized void stop() {
        shown.clear();
        following = false;
        states.removePlaceListener(onPlace);
        states.removeGoneListener(onGone);
        Runnable r = resting;
        resting = null;
        if (r != null) r.run();
    }

    private void placed(String window, Place p) {
        Place before = shown.replace(window, p);
        if (before == null) return;
        String chat = p.chatId();
        if (chat != null && !chat.equals(before.chatId())) {
            svc.setOpenChat(chat);
            wakeIfArchived(chat, p);
        }
        String server = p.spaceId();
        if (server != null && !server.equals(before.spaceId())) wakeIfArchived(server, p);
        settle();
    }

    /** {@code id}, opened at {@code p}: an archived one opened in the archive comes back at the bridge. */
    private void wakeIfArchived(String id, Place p) {
        Chat c = p.view() == View.ARCHIVED ? svc.chat(id) : null;
        if (c != null && c.archived()) svc.archivedChatOpened(id);
    }

    /** Wakes the archive at once when some window there shows it; rests it once none has for {@link #SETTLE_MS}. */
    private synchronized void settle() {
        if (showsIt()) {
            Runnable r = resting;
            resting = null;
            if (r != null) r.run();
            if (!awake) {
                awake = true;
                svc.setArchiveOpen(true);
            }
        } else if (awake && resting == null) {
            resting = later.after(SETTLE_MS, this::rest);
        }
    }

    private synchronized void rest() {
        resting = null;
        if (!awake || showsIt()) return;
        awake = false;
        svc.setArchiveOpen(false);
    }

    private boolean showsIt() {
        Set<String> there = states.present();
        return shown.entrySet().stream().anyMatch(e -> e.getValue().view() == View.ARCHIVED && there.contains(e.getKey()));
    }
}
