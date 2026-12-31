package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.ConnectionState;
import app.unichat.model.Message;

/**
 * Backend the UI talks to. Implementations: {@link MockChatService} (demo data) and
 * {@link app.unichat.matrix.MatrixChatService} (Matrix homeserver + mautrix bridges).
 *
 * <p>Threading: methods may be called from the JavaFX thread and must not block it (network work
 * goes to a background executor and returns a future). Listener callbacks may arrive on any
 * thread; the UI marshals them with {@code Platform.runLater}.
 *
 * <p>Model objects returned here are live: the service mutates them and then notifies listeners.
 */
public interface ChatService extends ChatSession, ChatReader, MediaSource, ChatMessaging, ChatPreferences, NetworkAccounts,
        ContactDirectory, GroupDirectory, ChatFolders, StickerSets, ArchiveWaking {

    interface Listener {
        /** Chat list membership, order or any chat field changed. */
        default void chatsChanged() { /* nothing by default */ }
        /** Messages of one chat were added, changed or removed. */
        default void messagesChanged(String chatId) { /* nothing by default */ }
        default void accountsChanged() { /* nothing by default */ }
        default void connectionChanged(ConnectionState state) { /* nothing by default */ }
        /** A new incoming message that should produce a desktop notification (respects mute). */
        default void incomingMessage(Chat chat, Message message) { /* nothing by default */ }
        /**
         * The person read {@code chatId} here (opening it, "mark read"): not one Unichat read for them (a loaded chat, a
         * read from their other computer). How far travels to their other computers ({@link SyncedReads}).
         */
        default void readHere(String chatId) { /* nothing by default */ }
        /** A chat reminder came due. */
        default void reminderDue(Chat chat) { /* nothing by default */ }
        /** A sticker set's stickers changed ({@link StickerSets#stickerPack}): a window showing it asks for it again. */
        default void stickerPackChanged(String url) { /* nothing by default */ }
    }

    /** What "Nuevo chat" can do for an account: list its contacts, search the network. */
    record ContactSupport(boolean list, boolean search) {}

    /** A server/group you're in on {@code network} that doesn't come into Unichat yet (a Discord server). */
    record GroupOffer(String id, String name) {}
}
