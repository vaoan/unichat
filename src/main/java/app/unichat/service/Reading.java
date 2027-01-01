package app.unichat.service;

import app.unichat.api.WindowState.Place;
import app.unichat.model.Chat;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * What a window shows is read: a chat opened in it, the chat open when it gets the focus back, and what arrives in a
 * chat a focused window shows. For every window of the session alike; the window marks nothing itself.
 */
final class Reading implements WindowFollower {
    private final ChatService svc;
    private final WindowStates states;
    /** The windows listening, each with the chat it shows ("" for none). */
    private final Map<String, String> open = new ConcurrentHashMap<>();
    /**
     * One instance: removePlaceListener takes away what addPlaceListener added; the same for the focus. Each holds this
     * weakly: the places are every session's, and held this one (and its service) while a window listened, ended or not.
     */
    private final BiConsumer<String, Place> onPlace;
    private final BiConsumer<String, Boolean> onFocus;
    private final ChatService.Listener onMessages = new ChatService.Listener() {
        @Override public void messagesChanged(String chatId) { arrived(chatId); }
    };
    private boolean following;

    Reading(ChatService svc, WindowStates states) {
        this.svc = svc;
        this.states = states;
        this.onPlace = app.unichat.support.WeakListener.two(this, Reading::placed, states::removePlaceListener);
        this.onFocus = app.unichat.support.WeakListener.two(this, Reading::focused, states::removeFocusListener);
    }

    @Override
    public synchronized void listening(String window, boolean on) {
        if (on) {
            String chat = states.of(window).place().chatId();
            open.put(window, chat == null ? "" : chat);
        } else {
            open.remove(window);
        }
        follow(!open.isEmpty());
    }

    @Override
    public synchronized void stop() {
        open.clear();
        follow(false);
    }

    private void follow(boolean on) {
        if (on == following) return;
        following = on;
        if (on) {
            states.addPlaceListener(onPlace);
            states.addFocusListener(onFocus);
            svc.addListener(onMessages);
        } else {
            states.removePlaceListener(onPlace);
            states.removeFocusListener(onFocus);
            svc.removeListener(onMessages);
        }
    }

    /** A chat opened in {@code window} is read. */
    private void placed(String window, Place p) {
        String chat = p.chatId();
        String now = chat == null ? "" : chat;
        String before = open.replace(window, now);
        if (before != null && !now.isEmpty() && !now.equals(before)) svc.markRead(now);
    }

    /** The focus back on {@code window}: the chat it shows is read. */
    private void focused(String window, boolean focused) {
        String chat = open.get(window);
        if (focused && chat != null && !chat.isEmpty()) svc.markRead(chat);
    }

    /** Something arrived in {@code chatId}: read when a window with the focus shows it. */
    private void arrived(String chatId) {
        boolean shown = open.entrySet().stream().anyMatch(e -> e.getValue().equals(chatId) && states.focused(e.getKey()));
        Chat c = shown ? svc.chat(chatId) : null;
        if (c != null && c.isUnread()) svc.markRead(chatId);
    }
}
