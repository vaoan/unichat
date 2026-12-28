package app.unichat.service;

import app.unichat.api.Picks;
import app.unichat.api.Timeline;
import app.unichat.model.Chat;
import app.unichat.model.KeptLine;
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
    /** The messages replies answer that aren't loaded, asked for on their own; the window told when one comes. */
    private final FarReplies far;

    Timelines(WindowViews views, String window) {
        this.views = views;
        this.window = window;
        this.menus = new MessageMenus(views.service(), this::loaded, new Library(), views.clock(), text -> views.toasts().tell(window, text));
        this.far = new FarReplies(views.service(), chatId -> views.openChats().rowsChanged(window, chatId));
    }

    /** This window's picks, the session's library: the reactions used most and the favourites. */
    private Picks picks() { return views.composing().picks(window); }

    /** What a message's menu and hover read of the library: the core's. */
    private final class Library implements MessageMenus.Library {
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
        return m != null ? m : LoadedMessages.of(views.service()).find(chatId, messageId);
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
    public List<Row> rows(String chatId, List<KeptLine> kept) {
        OlderView older = views.openChats().older(chatId);
        List<Message> messages = views.service().messages(chatId);
        Map<String, Message> byId = new java.util.HashMap<>();
        for (Message m : messages) byId.put(m.id(), m);
        built = new Built(chatId, Map.copyOf(byId));
        return threadRows.build(messages, kept, older.shown(), around(chatId));
    }

    @Override
    public List<Row> rowsOf(String chatId, List<String> messageIds) {
        Set<String> wanted = Set.copyOf(messageIds);
        List<Message> picked = views.service().messages(chatId).stream().filter(m -> wanted.contains(m.id())).toList();
        return threadRows.build(picked, List.of(), true, around(chatId));
    }

    /** What chat {@code chatId}'s rows are drawn in: whether it's a group, its far replies, the person's time zone and now. */
    private ThreadRows.Around around(String chatId) {
        Chat c = views.service().chat(chatId);
        return new ThreadRows.Around(c != null && c.group(), id -> far.of(chatId, id), views.clock().getZone(), views.clock().instant());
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
        java.util.Set<String> who = f.message().reactions().get(emoji);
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
