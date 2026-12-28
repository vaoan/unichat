package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
import app.unichat.model.SavedText;
import app.unichat.support.I18n;

/** What a snapshot shows that the demo's chats don't have by themselves, done in the core as the windows would see it. */
public final class SnapshotDemos {
    private final ChatService svc;
    private final OpenChats openChats;

    SnapshotDemos(ChatService svc, OpenChats openChats) {
        this.svc = svc;
        this.openChats = openChats;
    }

    /** Older texts other computers kept, above the open chat ({@code -Dunichat.overlay=kept}). */
    public void keptTexts() { openChats.kept().showDemo(); }

    /**
     * What {@code chatId}'s newest message said as the sheet shows it: as if written, corrected with AI, then edited
     * ({@code -Dunichat.overlay=savedText}); {@code none}: no copy of it ({@code savedText:none}).
     */
    public java.util.List<Saving.Version> savedVersions(String chatId, boolean none) {
        java.util.List<Message> shown = svc.messages(chatId);
        if (none || shown.isEmpty()) return java.util.List.of();
        Message m = shown.getLast();
        java.time.Instant at = m.timestamp();
        String said = m.body();
        return SavedVersions.of(java.util.List.of(
                new SavedText(m.id(), chatId, at, at, m.senderName(), m.senderId(), m.outgoing(), said.toLowerCase(java.util.Locale.ROOT), true),
                new SavedText(m.id(), chatId, at, at.plusSeconds(5), m.senderName(), m.senderId(), m.outgoing(), said + "…", false),
                new SavedText(m.id(), chatId, at, at.plusSeconds(90), m.senderName(), m.senderId(), m.outgoing(), said, false)));
    }

    /**
     * My newest message in {@code chatId} waiting for the connection, or ({@code failed}) given up ({@code sendNote}):
     * the core's message, every window told, never a window's copy.
     */
    public void sendNote(String chatId, boolean failed) {
        Chat chat = svc.chat(chatId);
        Message mine = svc.messages(chatId).stream().filter(Message::outgoing).reduce((a, b) -> b).orElse(null);
        if (chat == null || mine == null) return;
        mine.setStatus(failed ? MessageStatus.FAILED : MessageStatus.SENDING,
                failed ? I18n.t("send.failedNoConnection", chat.network().displayName()) : I18n.t("send.waitingForConnection"));
        openChats.tellAll(chatId);
    }
}
