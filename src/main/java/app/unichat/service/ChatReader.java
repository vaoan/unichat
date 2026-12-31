package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Message;
import org.jspecify.annotations.Nullable;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Reading chats and their messages. */
public interface ChatReader {
    /** All chats, including archived and bridge-bot chats; the UI filters and sorts. */
    @app.unichat.api.Reads
    List<Chat> chats();
    /** The chat, or null when there's none by that id. */
    @app.unichat.api.Reads
    @Nullable Chat chat(String chatId);
    /**
     * The server (a Discord server, a Telegram forum: a group space that isn't the bridge's own folder) chat {@code
     * chatId} is in, or null ({@link SpaceTree#serverOf}): the core has every chat, a window asks for this one.
     */
    default @Nullable Chat serverOf(String chatId) {
        return SpaceTree.serverOf(chat(chatId), chats());
    }
    /** Messages loaded so far for a chat, oldest first. */
    @app.unichat.api.Reads
    List<Message> messages(String chatId);
    /**
     * Message {@code id} of chat {@code chatId}, among those loaded; null when it isn't. Walks {@link #messages} (a copy
     * of them all); a service that keeps its messages by id answers from there.
     */
    default @Nullable Message loaded(String chatId, String id) {
        for (Message m : messages(chatId)) if (m.id().equals(id)) return m; // lesson-ok: loaded-by-walking (the default)
        return null;
    }
    /** Loads earlier history; completes with false when the start of the chat was reached. */
    CompletableFuture<Boolean> loadOlder(String chatId);
    /** Whether {@link #loadOlder} may still bring something: false once the chat's start is known to be loaded. */
    default boolean hasOlder(String chatId) {
        return true;
    }
    /**
     * One message by its id, when it isn't among those loaded (the original of a reply, far back in a big chat); not
     * added to the chat. Completes with null when it can't be had.
     */
    default CompletableFuture<@Nullable Message> message(String chatId, String messageId) {
        return CompletableFuture.completedFuture(null);
    }
}
