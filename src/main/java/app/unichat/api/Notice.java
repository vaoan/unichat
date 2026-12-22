package app.unichat.api;

/**
 * What the core tells the person about a chat: a message, a reminder, or that its notices go (the chat was read). The
 * texts are the core's, in the person's language, ready to show as they are.
 */
public record Notice(Kind kind, String chatId, String title, String body) {
    /** What the notice is. */
    public enum Kind { MESSAGE, REMINDER, CLEAR }
}
