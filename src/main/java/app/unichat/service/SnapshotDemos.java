package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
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
