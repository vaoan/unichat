package app.unichat.service;

import app.unichat.api.WindowState.Place;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * A chat a window shows that leaves the session (left, deleted) is no window's any more ({@link WindowStates#chatGone}):
 * the place has none, and every window draws that. Only a chat seen here goes: one a place keeps that hasn't synced yet
 * (a window opening where it was) stays, as it may still come.
 */
final class OpenChatGone implements WindowFollower {
    private final ChatService svc;
    private final WindowStates states;
    /** The windows listening, each with the chat it shows ("" for none). */
    private final Map<String, String> open = new ConcurrentHashMap<>();
    /** The chats shown that were here once. */
    private final Set<String> seen = ConcurrentHashMap.newKeySet();
    /** One instance: removePlaceListener takes away what addPlaceListener added. Holds this weakly (the places are every session's). */
    private final BiConsumer<String, Place> onPlace;
    private final ChatService.Listener onChats = new ChatService.Listener() {
        @Override public void chatsChanged() { changed(); }
    };
    private boolean following;

    OpenChatGone(ChatService svc, WindowStates states) {
        this.svc = svc;
        this.states = states;
        this.onPlace = app.unichat.support.WeakListener.two(this, OpenChatGone::placed, states::removePlaceListener);
    }

    @Override
    public synchronized void listening(String window, boolean on) {
        if (on) shows(window, states.of(window).place());
        else open.remove(window);
        follow(!open.isEmpty());
    }

    @Override
    public synchronized void stop() {
        open.clear();
        seen.clear();
        follow(false);
    }

    private void follow(boolean on) {
        if (on == following) return;
        following = on;
        if (on) {
            states.addPlaceListener(onPlace);
            svc.addListener(onChats);
        } else {
            states.removePlaceListener(onPlace);
            svc.removeListener(onChats);
        }
    }

    /** {@code window} moved: followed only while it listens. */
    private void placed(String window, Place p) {
        if (open.containsKey(window)) shows(window, p);
    }

    private void shows(String window, Place p) {
        String chat = p.chatId();
        open.put(window, chat == null ? "" : chat);
        if (chat != null && svc.chat(chat) != null) seen.add(chat);
    }

    /** The session's chats changed: one shown and seen that's no more is gone from every place. */
    private void changed() {
        for (String chat : Set.copyOf(open.values())) {
            if (chat.isEmpty()) continue;
            if (svc.chat(chat) != null) seen.add(chat);
            else if (seen.remove(chat)) states.chatGone(chat);
        }
    }
}
