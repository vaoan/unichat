package app.unichat.service;

import app.unichat.model.Message;
import org.jspecify.annotations.Nullable;

/**
 * Where a message of a chat is looked for by its id, among those loaded; null when it isn't: {@link ChatReader#loaded},
 * or a window's rows first ({@code Timelines}).
 */
@FunctionalInterface
interface LoadedMessages {
    @Nullable Message find(String chatId, String messageId);
}
