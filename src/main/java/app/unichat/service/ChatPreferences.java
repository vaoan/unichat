package app.unichat.service;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.concurrent.CompletableFuture;

/** What you change about a chat. */
public interface ChatPreferences {
    /** Sends a read receipt for the newest message and clears unread/marked-unread. */
    void markRead(String chatId);
    /**
     * Read on another of the person's computers as far as {@code messageId} (its id here): only while it's the newest
     * message someone else sent, here and on the server, and always privately (whatever the read receipts setting:
     * nothing is told for the person). The mark of unread is left as it is (it travels on its own). True once its
     * receipt went (or had); false when it wasn't sent (one came after, or it failed: asked again, it's tried again).
     */
    CompletableFuture<Boolean> markReadUpTo(String chatId, String messageId);
    CompletableFuture<Void> setMarkedUnread(String chatId, boolean unread);
    CompletableFuture<Void> setFavorite(String chatId, boolean favorite);
    CompletableFuture<Void> setLowPriority(String chatId, boolean lowPriority);
    /** What to save of what others send in this chat (Unichat's own choice: no network has it); empty: nothing. */
    default CompletableFuture<Void> setAutoSave(String chatId, java.util.Set<app.unichat.model.SaveKind> kinds) {
        return setAutoSave(chatId, false, kinds);
    }
    default java.util.Set<app.unichat.model.SaveKind> autoSaves(String chatId) { return autoSaves(chatId, false); }
    /** {@code mine}: what to save of what I send in this chat (the same kinds, chosen apart). */
    CompletableFuture<Void> setAutoSave(String chatId, boolean mine, java.util.Set<app.unichat.model.SaveKind> kinds);
    java.util.Set<app.unichat.model.SaveKind> autoSaves(String chatId, boolean mine);
    /** Whether the person chose to keep this chat's texts (either side), not only had them by default. */
    boolean textsChosen(String chatId);
    /** The profile hides what was shared in this chat (Unichat's own choice). */
    CompletableFuture<Void> setMediaHidden(String chatId, boolean hidden);
    boolean mediaHidden(String chatId);
    CompletableFuture<Void> setArchived(String chatId, boolean archived);
    CompletableFuture<Void> setMuted(String chatId, boolean muted);
    CompletableFuture<Void> setPinned(String chatId, boolean pinned);
    /** null clears the reminder. */
    CompletableFuture<Void> setReminder(String chatId, @Nullable Instant at);
    CompletableFuture<Void> leaveChat(String chatId);
    /** Each chat's options and the folders, as {@code preferences.json} holds them (what the cloud keeps). */
    byte[] preferencesJson();
    /**
     * Takes what another computer chose (from the cloud) in place of these, at once: the chats and folders show it.
     * False, and nothing changes, for a file that isn't one.
     */
    boolean adoptPreferences(byte[] json);
}
