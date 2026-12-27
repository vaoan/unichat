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

    /**
     * An AI button beside the box ({@code draft}: ⌘I writes a reply; {@code fix}: ⌘O corrects what's written): its id,
     * its icon's name, what it says now (pressed while working, it cancels) and whether it's working.
     */
    record AiButton(String id, String icon, String label, boolean busy) {}

    /** A line under the box while the AI works ("Writing with Claude…"); the window counts the seconds beside it. */
    record Working(String id, String text) {}

    /**
     * Text the core puts in the box of {@code chatId}, the chat the window shows: the AI's draft or correction, as an edit
     * the person can undo, with the selection after it ({@code from} to {@code to}: a gap to fill, or the caret at the end).
     * {@code rewrites}: the message of mine it rewrites while the box edits it, or null; whether it still fits when the
     * window applies it is {@link #applying}'s to say.
     */
    record BoxText(String chatId, String text, int from, int to, @Nullable String rewrites) {
        /** A draft or a correction: it fits whatever the box is doing. */
        public BoxText(String chatId, String text, int from, int to) {
            this(chatId, text, from, to, null);
        }
    }

    /**
     * What {@code chatId} shows: the texts waiting there, in the order they go, the ids of my messages being corrected,
     * the AI's buttons (none with the AI off) and what it's working on.
     */
    record WritingView(List<Queued> queued, List<String> fixing, List<AiButton> ai, List<Working> working) {}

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

    /**
     * The AI button {@code buttonId} pressed in {@code chatId}, with {@code text} what the box holds: it starts (a draft
     * answers the chat, built on the text; a correction corrects the text), or cancels the one working. What comes is
     * {@link #onText}'s for the chat shown, or that chat's draft with a toast; what fails, a toast.
     */
    void pressAi(String chatId, String buttonId, String text);

    /** "Reply with AI" on {@code messageId}: the box replies to it and a draft starts from {@code text}, unless one is working. */
    void replyWithAi(String chatId, String messageId, String text);

    /** The voice notes a draft of {@code chatId} would answer are transcribed now, so asking for the draft won't wait. */
    void hearAhead(String chatId);

    /**
     * The window, showing {@code shownChat}, is about to apply {@code t}: whether to. Only in the chat it's for, and a
     * rewrite only while the box still edits that message (it travels apart from the edit's end). For a rewrite the core
     * says how it went (ready, or that it came too late).
     */
    boolean applying(BoxText t, @Nullable String shownChat);

    /** Hears what the core puts in the box ({@link BoxText}); null stops. */
    void onText(java.util.function.@Nullable Consumer<BoxText> listener);

    /** Hears that the view changed (ask {@link #view} again); null stops. */
    void onChanged(@Nullable Runnable listener);
}
