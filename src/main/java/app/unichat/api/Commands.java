package app.unichat.api;

import app.unichat.model.Chat;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * One window's commands: the command bar (⌘K) as the core finds it, and what an action is the core's to do. A window
 * draws {@link #find}'s offers, opens an offer's chat or does its action, and hands every action it gets from a key or
 * an offer to {@link #run} first; what that leaves (moving the focus, opening Settings) it does itself.
 */
public interface Commands {
    /**
     * Something the command bar offers: a chat to open ({@code chat}, all a row needs to draw it, its action
     * {@link KeyAction#NONE}) or a command ({@code action}, no chat); its label, the line beside it (the chat's network,
     * or the command's keys) and its id.
     */
    record Offer(String id, String label, String hint, @Nullable Chat chat, KeyAction action) {
        /** The chat's id; null for a command. */
        public @Nullable String chatId() {
            return chat == null ? null : chat.id();
        }
    }

    /**
     * What the bar offers for {@code query}: the chats that match it first (6 with nothing typed, at most 30, archived
     * ones and bridge bots too, never a server), then the commands whose label holds it.
     */
    List<Offer> find(String query);

    /**
     * Does {@code action} when it's the core's (a list, new chat, archiving or reading the open chat, the text size, older
     * chats), saying it in a toast where it says something: true. False when it's the window's to do.
     */
    boolean run(KeyAction action);
}
