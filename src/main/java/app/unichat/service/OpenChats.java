package app.unichat.service;

import app.unichat.api.Timeline.OlderView;
import app.unichat.api.Timeline.PinsView;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
import app.unichat.model.PinnedMessage;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The open chats of a session's windows, as the core keeps them: each chat's older history and its one load at a time,
 * the pin each window's bar shows, and who hears that a chat's pins, history or kept texts changed. Shared by every window's
 * {@link Timelines}; a window gone takes its own with it.
 */
final class OpenChats {
    /** Fewer messages than this, and a chat opened loads older ones by itself: nothing to scroll for. */
    static final int FEW = 20;

    private final ChatService svc;
    private final PinnedMessages pins;
    /** Where a window is told something about its chat (a load that failed by itself). */
    private final BiConsumer<String, String> toast;
    /** The load going per chat: a second ask joins it. */
    private final Map<String, CompletableFuture<Boolean>> loading = new ConcurrentHashMap<>();
    /** The chats whose start is loaded, since a window last opened them. */
    private final Set<String> started = ConcurrentHashMap.newKeySet();
    /** The pin each window's bar shows, per chat ({@link #key}). */
    private final Map<String, Integer> pinShown = new ConcurrentHashMap<>();
    /** Each window's listener. */
    private final Map<String, Consumer<String>> listeners = new ConcurrentHashMap<>();
    /** One instance: removeListener takes away what addListener added. */
    private final Consumer<String> onPins = this::pinsChanged;
    private boolean hearingPins; // guarded by this
    private volatile boolean stopped;
    /** The older texts the person's computers kept, above each chat at its start. */
    private final KeptTexts kept;

    OpenChats(ChatService svc, PinnedMessages pins, BiConsumer<String, String> toast, java.util.function.Supplier<app.unichat.api.@Nullable CloudSync> cloud) {
        this.svc = svc;
        this.pins = pins;
        this.toast = toast;
        this.kept = new KeptTexts(svc, cloud, this::tellAll);
    }

    /** The kept texts above the chats. */
    KeptTexts kept() { return kept; }

    private static String key(String window, String chatId) { return window + "\n" + chatId; }

    // ---- who hears

    /** {@code window} hears its chats' changes with {@code listener} from now; null stops. Pins are heard while anyone listens. */
    synchronized void listen(String window, @Nullable Consumer<String> listener) {
        if (listener == null || stopped) listeners.remove(window);
        else listeners.put(window, listener);
        kept.listening(window, listeners.containsKey(window));
        boolean want = !listeners.isEmpty();
        if (want == hearingPins) return;
        hearingPins = want;
        if (want) pins.addListener(onPins);
        else pins.removeListener(onPins);
    }

    /** {@code window} went: what it heard and the pins it showed go with it. */
    void gone(String window) {
        listen(window, null);
        pinShown.keySet().removeIf(k -> k.startsWith(window + "\n"));
    }

    /** The session ended: nothing more is heard or loaded. */
    void stop() {
        stopped = true;
        for (String w : List.copyOf(listeners.keySet())) listen(w, null);
        kept.stop();
        pinShown.clear();
    }

    /** My newest message in {@code chatId} waiting for the connection, or ({@code failed}) given up (snapshot diagnostics). */
    void showDemoSendNote(String chatId, boolean failed) {
        Chat chat = svc.chats().stream().filter(c -> c.id().equals(chatId)).findFirst().orElse(null);
        Message mine = svc.messages(chatId).stream().filter(Message::outgoing).reduce((a, b) -> b).orElse(null);
        if (chat == null || mine == null) return;
        mine.setStatus(failed ? MessageStatus.FAILED : MessageStatus.SENDING,
                failed ? I18n.t("send.failedNoConnection", chat.network().displayName()) : I18n.t("send.waitingForConnection"));
        tellAll(chatId);
    }

    /** Each window listening, one failing (a window gone mid-call) never keeping the others, nor a load, from going on. */
    private void tellAll(String chatId) {
        listeners.values().forEach(l -> told(l, chatId));
    }

    /** {@code window}'s rows of chat {@code chatId} changed (a reply's original came): it asks them again. */
    void rowsChanged(String window, String chatId) {
        tell(window, chatId);
    }

    private void tell(String window, String chatId) {
        Consumer<String> l = listeners.get(window);
        if (l != null) told(l, chatId);
    }

    private static void told(Consumer<String> l, String chatId) {
        try {
            l.accept(chatId);
        } catch (RuntimeException e) {
            System.err.println("A window wasn't told of its chat: " + e.getClass().getSimpleName());
        }
    }

    /** A chat's pins changed under {@code chatKey}: every chat kept under it is told. */
    private void pinsChanged(String chatKey) {
        for (Chat c : svc.chats()) if (c.id().equals(chatKey) || chatKey.equals(c.prefKey())) tellAll(c.id());
    }

    // ---- older history

    /** Whether chat {@code chatId} may have older messages to load. */
    boolean hasMore(String chatId) {
        return !started.contains(chatId) && svc.hasOlder(chatId);
    }

    OlderView older(String chatId) {
        boolean busy = loading.containsKey(chatId);
        return new OlderView(busy || hasMore(chatId), busy, I18n.t(busy ? "thread.olderLoading" : "thread.older"));
    }

    /** Older messages of {@code chatId}, one load at a time; nothing past its start. */
    CompletableFuture<Boolean> loadOlder(String chatId) {
        if (stopped || !hasMore(chatId)) return CompletableFuture.completedFuture(false);
        boolean[] made = new boolean[1];
        CompletableFuture<Boolean> going = loading.computeIfAbsent(chatId, id -> {
            made[0] = true;
            return new CompletableFuture<>();
        });
        if (!made[0]) return going;
        tellAll(chatId); // "Loading…"
        var _ = svc.loadOlder(chatId).whenComplete((more, err) -> {
            if (err == null && Boolean.FALSE.equals(more)) started.add(chatId);
            loading.remove(chatId);
            // Answered first: what's told after can't keep the load from answering.
            if (err != null) going.completeExceptionally(new IllegalStateException(I18n.t("thread.olderFailed", Errors.message(err)), err));
            else going.complete(!Boolean.FALSE.equals(more));
            tellAll(chatId);
        });
        return going;
    }

    /** {@code window} shows {@code chatId} from now: its bar on the newest pin, and a short chat loads more by itself. */
    void opened(String window, String chatId) {
        pinShown.remove(key(window, chatId));
        started.remove(chatId);
        if (svc.messages(chatId).size() < FEW && hasMore(chatId)) {
            var _ = loadOlder(chatId).whenComplete((more, err) -> {
                if (err != null) toast.accept(window, Errors.message(err));
            });
        }
    }

    // ---- pins

    private List<PinnedMessage> pinsOf(String chatId) {
        Chat c = svc.chat(chatId);
        return c == null ? List.of() : pins.of(pins.keyFor(c));
    }

    /** The pin {@code window}'s bar shows on {@code chatId}, within its pins (they may have gone meanwhile); -1 for none. */
    private int shown(String window, String chatId, List<PinnedMessage> all) {
        if (all.isEmpty()) return -1;
        return Math.min(pinShown.getOrDefault(key(window, chatId), 0), all.size() - 1);
    }

    @Nullable PinsView pins(String window, String chatId) {
        List<PinnedMessage> all = pinsOf(chatId);
        int at = shown(window, chatId, all);
        if (at < 0) return null;
        PinnedMessage p = all.get(at);
        String text = p.sender().isEmpty() ? p.preview() : p.sender() + ": " + p.preview();
        return new PinsView(I18n.t("pinned.title"), all.size() > 1 ? I18n.t("pinned.count", at + 1, all.size()) : "", text,
                I18n.t("pinned.goTo", text), I18n.t("pinned.unpin"));
    }

    /** The message the bar's pin is, found loading history; the bar moves on to the next (as Telegram's). */
    CompletableFuture<String> goToPin(String window, String chatId) {
        List<PinnedMessage> all = pinsOf(chatId);
        int at = shown(window, chatId, all);
        if (at < 0) return gone();
        pinShown.put(key(window, chatId), (at + 1) % all.size());
        tell(window, chatId);
        return find(chatId, all.get(at), true);
    }

    /** {@code pin}'s message in {@code chatId}, its history loaded page by page ({@code mayLoad}) until it's there. */
    private CompletableFuture<String> find(String chatId, PinnedMessage pin, boolean mayLoad) {
        List<Message> loaded = svc.messages(chatId);
        for (Message m : loaded) if (PinnedMessages.same(m, pin)) return CompletableFuture.completedFuture(m.id()); // by when and what too
        Instant sent = pin.sentAt();
        boolean past = sent != null && !loaded.isEmpty() && loaded.getFirst().timestamp().isBefore(sent);
        if (past || !mayLoad || !hasMore(chatId)) return gone(); // loaded past when it was sent, or all of it: it isn't there
        return loadOlder(chatId).thenCompose(more -> find(chatId, pin, more));
    }

    private static CompletableFuture<String> gone() {
        return CompletableFuture.failedFuture(new IllegalStateException(I18n.t("pinned.gone")));
    }

    /** Unpins the pin {@code window}'s bar shows on {@code chatId}. */
    void unpin(String window, String chatId) {
        Chat c = svc.chat(chatId);
        List<PinnedMessage> all = pinsOf(chatId);
        int at = shown(window, chatId, all);
        if (c != null && at >= 0) pins.unpin(pins.keyFor(c), all.get(at).messageId());
    }
}
