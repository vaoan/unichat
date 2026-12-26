package app.unichat.service;

import app.unichat.api.Timeline;
import app.unichat.model.Chat;
import app.unichat.model.KeptLine;
import app.unichat.model.Message;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.List;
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

    Timelines(WindowViews views, String window) {
        this.views = views;
        this.window = window;
        this.menus = new MessageMenus(views.service(), views.clock(), text -> views.toasts().tell(window, text));
    }

    /** The message and its chat, or null when the session has either no more. */
    private record Found(Chat chat, Message message) {}

    private @Nullable Found find(String chatId, String messageId) {
        ChatService svc = views.service();
        Chat c = svc.chat(chatId);
        if (c == null) return null;
        for (Message m : svc.messages(chatId)) if (m.id().equals(messageId)) return new Found(c, m);
        return null;
    }

    @Override
    public List<MessageItem> menu(String chatId, String messageId, Asking asking) {
        Found f = find(chatId, messageId);
        return f == null ? List.of() : menus.menu(f.chat(), f.message(), asking);
    }

    @Override
    public Hover hover(String chatId, String messageId, Asking asking) {
        Found f = find(chatId, messageId);
        return f == null ? new Hover(false, List.of(), false, false) : menus.hover(f.chat(), f.message(), asking);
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
        return ThreadRows.build(views.service().messages(chatId), kept, older.shown(), views.clock().getZone(), views.clock().instant());
    }

    @Override
    public List<Row> rowsOf(String chatId, List<String> messageIds) {
        java.util.Set<String> wanted = java.util.Set.copyOf(messageIds);
        List<Message> picked = views.service().messages(chatId).stream().filter(m -> wanted.contains(m.id())).toList();
        return ThreadRows.build(picked, List.of(), true, views.clock().getZone(), views.clock().instant());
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
    public void opened(String chatId) { views.openChats().opened(window, chatId); }

    @Override
    public void onChanged(@Nullable Consumer<String> listener) { views.openChats().listen(window, listener); }
}
