package app.unichat.service;

import app.unichat.api.Picks;
import app.unichat.api.Timeline;
import app.unichat.model.Chat;
import app.unichat.model.MediaLibrary;
import app.unichat.model.Message;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * One window's open chat as the core draws it ({@link Timeline}), made by {@link WindowViews#timeline}: a message's
 * menu and its hover buttons ({@link MessageMenus}), and what choosing an item the core does does; its pins and older
 * history ({@link OpenChats}, shared by every window).
 */
final class Timelines implements Timeline {
    private final WindowViews views;
    private final String window;
    private final MessageMenus menus;
    /** Its rows, built again at each change: each message's content kept while it stays the same. */
    private final ThreadRows threadRows = new ThreadRows();
    /**
     * The stickers and GIFs already seen here, each chat's messages' ids: each kept among the recents once. A chat's
     * set holds only messages it has loaded (a count bound would let a long chat's first ones be seen again at each
     * build); the chats are bounded instead, one opened again after many others seeing its stickers again once.
     */
    private final Map<String, Set<String>> seenOnce = app.unichat.support.BoundedMap.byUse(64);
    /** The messages replies answer that aren't loaded, asked for on their own; the window told when one comes (its own, kept). */
    private final FarReplies far;
    /** The places of the spoilers revealed in this window, by chat and message ({@link Spoilers}), with the words they're in. */
    private final Map<String, Shown> revealed = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Spoilers revealed in a message's {@code words} (their hash): an edit is other words, whose spoilers weren't the ones
     * revealed, while a reaction or a status leaves them as they were.
     */
    private record Shown(int words, Set<Integer> places) {
        Set<Integer> of(int now) { return words == now ? places : Set.of(); }
    }

    Timelines(WindowViews views, String window) {
        this.views = views;
        this.window = window;
        this.menus = new MessageMenus(views.service(), this::loaded, new PicksLibrary(), views.clock(), text -> views.toasts().tell(window, text));
        this.far = views.openChats().far(window);
    }

    /** This window's picks, the session's library: the reactions used most and the favourites. */
    private Picks picks() { return views.composing().picks(window); }

    /** What a message's menu and hover read of the library: the core's. */
    private final class PicksLibrary implements MessageMenus.Library {
        @Override public List<String> quick() { return picks().quickReactions(app.unichat.service.picks.EmojiList.QUICK.size()); }

        @Override public boolean favorite(MediaLibrary.Item item) { return picks().isFavorite(item); }
    }

    /** The message and its chat, or null when the session has either no more. */
    private record Found(Chat chat, Message message) {}

    /** The messages of the rows this window was answered last, by id: one chat's. */
    private record Built(String chatId, Map<String, Message> byId) {}

    /** A row's menu, hover and pills look here first: walking the chat copied all of it for each row drawn. */
    private volatile Built built = new Built("", Map.of());

    private @Nullable Message loaded(String chatId, String messageId) {
        Built b = built;
        Message m = b.chatId().equals(chatId) ? b.byId().get(messageId) : null;
        return m != null ? m : views.service().loaded(chatId, messageId);
    }

    private @Nullable Found find(String chatId, String messageId) {
        Chat c = views.service().chat(chatId);
        if (c == null) return null;
        Message m = loaded(chatId, messageId);
        return m == null ? null : new Found(c, m);
    }

    @Override
    public List<MessageItem> menu(String chatId, String messageId, Asking asking) {
        Found f = find(chatId, messageId);
        return f == null ? List.of() : menus.menu(f.chat(), f.message(), asking);
    }

    @Override
    public Hover hover(String chatId, String messageId) {
        Found f = find(chatId, messageId);
        return f == null ? new Hover(false, List.of(), false, false) : menus.hover(f.chat(), f.message());
    }

    @Override
    public Set<Act> offers(String chatId, String messageId) {
        Found f = find(chatId, messageId);
        return f == null ? Set.of() : menus.offers(f.chat(), f.message());
    }

    @Override
    public CompletableFuture<Void> act(String chatId, String messageId, String itemId, Asking asking) {
        Found f = find(chatId, messageId);
        if (f == null) return CompletableFuture.failedFuture(new IllegalStateException(I18n.t("menu.gone")));
        return menus.act(f.chat(), f.message(), itemId, asking);
    }

    @Override
    public List<Row> rows(String chatId) {
        OlderView older = views.openChats().older(chatId);
        List<Message> messages = views.service().messages(chatId);
        Map<String, Message> byId = new java.util.HashMap<>();
        for (Message m : messages) byId.put(m.id(), m);
        built = new Built(chatId, Map.copyOf(byId));
        seen(chatId, messages, true);
        Chat c = views.service().chat(chatId);
        List<Row> kept = c == null ? List.of()
                : views.openChats().kept().rows(c, messages, older.shown(), views.clock().getZone(), views.clock().instant());
        List<Row> rows = threadRows.build(messages, around(chatId, m -> shown(chatId, m)));
        if (kept.isEmpty()) return rows;
        List<Row> all = new java.util.ArrayList<>(kept);
        all.addAll(rows);
        return all;
    }

    @Override
    public List<Row> rowsOf(String chatId, List<String> messageIds) {
        Set<String> wanted = Set.copyOf(messageIds);
        List<Message> picked = views.service().messages(chatId).stream().filter(m -> wanted.contains(m.id())).toList();
        seen(chatId, picked, false);
        // A capture is shown to others: what this window revealed stays hidden in it.
        return threadRows.build(picked, around(chatId, m -> Set.of()));
    }

    /**
     * The stickers and GIFs a window is given rows of are seen: kept among the recents here, where the rows are built.
     * The window telling it from drawing each row waited on the core there (2026-12-30).
     */
    private void seen(String chatId, List<Message> messages, boolean all) {
        Set<String> before;
        synchronized (seenOnce) {
            before = seenOnce.computeIfAbsent(chatId, k -> new java.util.HashSet<>());
            // All its loaded messages given: what's no longer loaded is let go (it can't be drawn without being loaded).
            if (all) before.retainAll(messages.stream().map(Message::id).collect(java.util.stream.Collectors.toSet()));
        }
        Picks p = null;
        for (Message m : messages) {
            String url = m.mediaUrl();
            // A link's GIF is on the web, not on the server: nothing the library could send again.
            if (!MessageActions.isStickerOrGif(m) || url == null || !url.startsWith(app.unichat.model.Mxc.SCHEME)) continue;
            // Each message once, as when its row was first drawn: the library telling a change redraws the rows,
            // and telling it again at each build would never end.
            synchronized (seenOnce) {
                if (!before.add(m.id())) continue;
            }
            if (p == null) p = picks();
            p.seen(MediaLibrary.of(m));
        }
    }

    /**
     * What chat {@code chatId}'s rows are drawn in: whether it's a group, its far replies, the person's time zone and now,
     * each message's buttons and pills, and the spoilers revealed in this window.
     */
    private ThreadRows.Around around(String chatId, java.util.function.Function<Message, Set<Integer>> shown) {
        ChatService svc = views.service();
        Chat c = svc.chat(chatId);
        if (c == null) {
            return new ThreadRows.Around(false, id -> far.of(chatId, id), views.clock().getZone(), views.clock().instant(),
                    m -> ThreadRows.Actions.NONE, shown);
        }
        String me = svc.myUserId();
        java.util.function.Function<Message, HoverBar> bars = menus.hoverBars(c);
        return new ThreadRows.Around(c.group(), id -> far.of(chatId, id), views.clock().getZone(), views.clock().instant(),
                m -> new ThreadRows.Actions(bars.apply(m), ReactionPills.of(m, c, me)), shown);
    }

    private static String key(String chatId, String messageId) { return chatId + "\n" + messageId; }

    /** The places of {@code m}'s spoilers revealed in this window, while its words are the ones they were revealed in. */
    private Set<Integer> shown(String chatId, Message m) {
        Shown s = revealed.get(key(chatId, m.id()));
        return s == null ? Set.of() : s.of(words(m));
    }

    private static int words(Message m) { return MessageContents.of(m).words().hashCode(); }

    @Override
    public void reveal(String chatId, String messageId, int veil) {
        Message m = loaded(chatId, messageId);
        if (m == null) return;
        String key = key(chatId, messageId);
        List<app.unichat.api.MessageTree.Part> parts = MessageContents.of(m).words();
        int words = parts.hashCode();
        boolean[] changed = {false};
        // In one step: two veils pressed at once each count from what the other revealed, and neither is lost.
        revealed.compute(key, (k, was) -> {
            Set<Integer> shown = was == null ? Set.of() : was.of(words);
            int place = Spoilers.at(parts, shown, veil);
            if (place < 0) return was;
            Set<Integer> now = new java.util.HashSet<>(shown);
            now.add(place);
            changed[0] = true;
            return new Shown(words, Set.copyOf(now));
        });
        if (changed[0]) views.openChats().rowsChanged(window, chatId);
    }

    @Override
    public @Nullable Header header(String chatId) {
        ChatService svc = views.service();
        Chat c = svc.chat(chatId);
        return c == null ? null : ChatHeaders.of(c, svc.serverOf(chatId), Accounts.forChat(svc, c));
    }

    @Override
    public List<Pill> reactions(String chatId, String messageId) {
        Found f = find(chatId, messageId);
        return f == null ? List.of() : ReactionPills.of(f.message(), f.chat(), views.service().myUserId());
    }

    @Override
    public CompletableFuture<Void> react(String chatId, String messageId, String emoji) {
        Found f = find(chatId, messageId);
        if (f == null) return CompletableFuture.failedFuture(new IllegalStateException(I18n.t("menu.gone")));
        ChatService svc = views.service();
        Set<String> who = f.message().reactions().get(emoji);
        if (who == null || !who.contains(svc.myUserId())) picks().reacted(emoji); // put on: a use; taken away: none
        return svc.toggleReaction(chatId, messageId, emoji);
    }

    @Override
    public SharedView shared(String chatId) {
        ChatService svc = views.service();
        if (svc.mediaHidden(chatId)) return new SharedView(List.of());
        return SharedMedia.of(svc.messages(chatId), views.clock().getZone());
    }

    @Override
    public List<String> gallery(String chatId, String messageId) {
        List<Message> pictures = Viewing.pictures(views.service().messages(chatId));
        if (pictures.stream().noneMatch(m -> m.id().equals(messageId))) return List.of(messageId);
        return pictures.stream().map(Message::id).toList();
    }

    /** Whether {@code m} of {@code c} can be picked for {@code purpose}: what its menu offers, or for a capture, what the server has. */
    private boolean pickable(Chat c, Message m, PickFor purpose) {
        return switch (purpose) {
            case FORWARD -> menus.offers(c, m).contains(Act.FORWARD);
            case DELETE -> menus.offers(c, m).contains(Act.DELETE_FOR_ALL);
            // Only what the server has can be an end: one still going out changes its id when it arrives, and the range emptied.
            case CAPTURE -> m.status().onServer();
        };
    }

    /** Runs {@code f} on chat {@code chatId}'s messages and what's fit for picking there; nothing picked for a chat gone. */
    private Picking picks(String chatId, PickFor purpose, PickStep f) {
        Chat c = views.service().chat(chatId);
        if (c == null) return Picking.OFF;
        return f.run(views.service().messages(chatId), m -> pickable(c, m, purpose), views.clock().getZone());
    }

    @FunctionalInterface
    private interface PickStep {
        Picking run(List<Message> chat, java.util.function.Predicate<Message> pickable, java.time.ZoneId zone);
    }

    /** What this window is picking for in chat {@code chatId}, so its rule; any for none. */
    private PickFor purpose(String chatId) {
        PickFor p = views.pickings().purpose(window, chatId);
        return p == null ? PickFor.FORWARD : p;
    }

    @Override
    public Picking picking(String chatId) {
        return picks(chatId, purpose(chatId), (chat, ok, zone) -> views.pickings().view(window, chatId, chat, ok, zone));
    }

    @Override
    public Picking startPicking(String chatId, PickFor purpose, String messageId) {
        return picks(chatId, purpose, (chat, ok, zone) -> views.pickings().start(window, chatId, purpose, messageId, chat, ok, zone));
    }

    @Override
    public Picking pickMessage(String chatId, String messageId, boolean extend) {
        return picks(chatId, purpose(chatId), (chat, ok, zone) -> views.pickings().click(window, chatId, messageId, extend, chat, ok, zone));
    }

    @Override
    public Picking removePickEnd(String chatId, boolean start) {
        return picks(chatId, purpose(chatId), (chat, ok, zone) -> views.pickings().removeEnd(window, chatId, start, chat, ok, zone));
    }

    @Override
    public void endPicking(String chatId) { views.pickings().end(window, chatId); }

    @Override
    public @Nullable PinsView pins(String chatId) { return views.openChats().pins(window, chatId); }

    @Override
    public CompletableFuture<String> goToPin(String chatId) { return views.openChats().goToPin(window, chatId); }

    @Override
    public void unpin(String chatId) { views.openChats().unpin(window, chatId); }

    @Override
    public OlderView older(String chatId) { return views.openChats().older(chatId); }

    @Override
    public CompletableFuture<Boolean> loadOlder(String chatId) { return views.openChats().loadOlder(chatId); }

    @Override
    public void opened(String chatId) {
        far.opened(chatId); // what wasn't had is asked again
        views.openChats().opened(window, chatId);
    }

    @Override
    public void onChanged(@Nullable Consumer<String> listener) { views.openChats().listen(window, listener); }
}
