package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * One window's AI around its message box as the core runs it ({@link #view}): the texts of a chat waiting to be
 * corrected before they go, and my messages being corrected after they went. A window draws them, again at each
 * {@link #onChanged}, and tells the core what the person pressed. What a text says is the person's own; what it
 * answers ({@code wouldAnswer}) quotes someone else, as text.
 */
public interface Writing {
    /**
     * A text waiting in its chat to be corrected before it goes: its number (for {@link #cancelQueued} and
     * {@link #sendQueuedNow}), what the row says, what it would answer if others write meanwhile ("" for nothing), and
     * the names of its two buttons ("send as written", "cancel"), each naming the text.
     */
    record Queued(long n, String text, String wouldAnswer, String sendNow, String cancel) {}

    /** What {@code chatId} shows: the texts waiting there, in the order they go, and the ids of my messages being corrected. */
    record WritingView(List<Queued> queued, List<String> fixing) {}

    /** What the window shows now for {@code chatId} (null: none open, nothing). */
    WritingView view(@Nullable String chatId);

    /** Stops correcting waiting text {@code n} of {@code chatId}, and nothing of it goes; one gone changes nothing. */
    void cancelQueued(String chatId, long n);

    /** Sends waiting text {@code n} of {@code chatId} as written, in its turn, whatever its correction says. */
    void sendQueuedNow(String chatId, long n);

    /**
     * "Fix with AI" on my message {@code messageId} already sent: corrected apart from the box and edited by itself,
     * said as it ends; asked again while going, nothing more starts. Done once edited or left as it was.
     */
    CompletableFuture<Void> fixMessage(String chatId, String messageId);

    /** Hears that the view changed (ask {@link #view} again); null stops. */
    void onChanged(@Nullable Runnable listener);
}
