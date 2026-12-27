package app.unichat.service;

import app.unichat.model.Message;
import org.jspecify.annotations.Nullable;

/** A message of a chat by its id, among those loaded; null when it isn't. */
@FunctionalInterface
interface LoadedMessages {
    @Nullable Message find(String chatId, String messageId);

    /** By walking the chat's messages: a copy of them all each time (in Matrix, under the sync's lock). */
    static LoadedMessages of(ChatReader chats) {
        return (chatId, messageId) -> {
            for (Message m : chats.messages(chatId)) if (m.id().equals(messageId)) return m;
            return null;
        };
    }
}
