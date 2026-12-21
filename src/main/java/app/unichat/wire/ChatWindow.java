package app.unichat.wire;

import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.service.ChatService;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * What a web window does with the chats: read them, write in them, hear what changes. Nothing more of the service
 * (no files sent from this computer, no accounts, no settings): whoever holds its token can do no more than this.
 */
public interface ChatWindow {
    List<Chat> chats();

    @Nullable Chat chat(String chatId);

    List<Message> messages(String chatId);

    CompletableFuture<Void> sendText(String chatId, String text, @Nullable String replyToId);

    void addListener(ChatService.Listener listener);

    void removeListener(ChatService.Listener listener);

    String myDisplayName();

    /** The session's service, seen through this. */
    static ChatWindow of(ChatService svc) {
        return new ChatWindow() {
            @Override public List<Chat> chats() { return svc.chats(); }
            @Override public @Nullable Chat chat(String chatId) { return svc.chat(chatId); }
            @Override public List<Message> messages(String chatId) { return svc.messages(chatId); }
            @Override public CompletableFuture<Void> sendText(String chatId, String text, @Nullable String replyToId) {
                return svc.sendText(chatId, text, replyToId);
            }
            @Override public void addListener(ChatService.Listener listener) { svc.addListener(listener); }
            @Override public void removeListener(ChatService.Listener listener) { svc.removeListener(listener); }
            @Override public String myDisplayName() { return svc.myDisplayName(); }
        };
    }
}
