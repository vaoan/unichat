package app.unichat.api;

/**
 * What the core tells the person about a chat: a message, a reminder, or that its notices go (the chat was read). The
 * texts are the core's, in the person's language, ready to show as they are: the computer's notice shows its
 * {@code title} and {@code body}, a window that draws it in a line of its own shows {@code line} ("Ana: hola").
 */
public record Notice(Kind kind, String chatId, String title, String body, String line) {
    /** What the notice is. */
    public enum Kind { MESSAGE, REMINDER, CLEAR }
}
