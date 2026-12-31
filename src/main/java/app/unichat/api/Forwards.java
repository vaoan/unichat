package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Forwarding, deleting for everyone and sending a capture, as the core runs them for one window: what each sheet asks
 * and offers, the chats one can send to, what a forward says about where it came from, and the forward going on. A
 * window draws the sheets and the bar, and says what the person chose.
 */
public interface Forwards {
    /** What a forward can say, or how it goes: its id ({@code who}, {@code where}, {@code when}, {@code gifs}), label and whether it starts on. */
    record Option(String id, String label, boolean on) {}

    /**
     * The forward sheet for messages of a chat: its title, the search's text, the label over what it says and its
     * options (who, where, when; Ajustes' choice to start), the GIF option (null: no GIF that came as a video goes),
     * and its buttons.
     */
    record ForwardSheet(String title, String search, String sayLabel, List<Option> says, @Nullable Option gifs, String send,
                        String cancel) {}

    /**
     * A chat one can send to: its id, name and network, what a screen reader says of it chosen and not, and its picture
     * (drawn with it, never asked of the core).
     */
    record Target(String chatId, String title, String network, String chosenA11y, String notChosenA11y, ChatList.Picture picture) {}

    /** A question asked before deleting: its title, what it says, and its two answers (the safe one focused). */
    record Question(String title, String text, String go, String cancel) {}

    /**
     * The forward going on, as its bar draws it: whether there is one to show, how far (0 to 1), "3 of 5", what it does
     * now, the message going (or why some failed), the chat it goes to (its id, to open it, and "to Buga"), whether it
     * can still be stopped, its icon ({@code forward}, {@code check} or {@code error}) and what a screen reader says.
     */
    record Going(boolean shown, double progress, String count, String what, String detail, @Nullable String whereChat,
                 String where, boolean stoppable, String icon, String a11y) {
        /** Nothing going. */
        public static final Going NONE = new Going(false, 0, "", "", "", null, "", false, "forward", "");
    }

    /** The sheet for forwarding {@code messageIds} of {@code chatId}, in the order they go. */
    ForwardSheet forwardSheet(String chatId, List<String> messageIds);

    /** The chats one can write in that {@code query} finds (the ⌘K's search), of any network. */
    List<Target> targets(String query);

    /** "Choose one or more chats", or how many are chosen. */
    String chosen(int count);

    /** What the copies will say about where they came from, with {@code says} chosen (ids of {@link Option}). */
    String preview(String chatId, List<String> messageIds, List<String> says);

    /**
     * Forwards {@code messageIds} of {@code chatId} to {@code to}, one at a time, saying what {@code says} chooses (and
     * GIFs as GIFs when it holds {@code gifs}); {@link #going} follows it.
     */
    void forward(String chatId, List<String> messageIds, List<String> to, List<String> says);

    /** The forward going on, or the last one until closed. */
    Going going();

    /** Stops what's left of the forward going. */
    void stopGoing();

    /** Takes the finished forward off the bar. */
    void closeGoing();

    /** The first question before deleting {@code messageIds} of {@code chatId} for everyone: what goes. */
    Question deleteFirst(String chatId, List<String> messageIds);

    /** The second: "Are you sure?". */
    Question deleteSure(String chatId, List<String> messageIds);

    /** Deletes {@code messageIds} of {@code chatId} for everyone, one at a time in order; a toast says how it went. */
    CompletableFuture<Void> delete(String chatId, List<String> messageIds);

    /**
     * Writes a capture of {@code chatId} as PNG files, in order, into a folder of its own with what's made for sending
     * (swept after a day). Done with the files; anything that isn't a PNG is refused.
     */
    CompletableFuture<List<Path>> captureFiles(String chatId, List<byte[]> pictures);

    /**
     * The same, into {@code folder} the person chose on this disk (never over a file there). Never served to a window
     * that isn't on this disk ({@code wire/NeverServed}): a folder handle it holds isn't one the person chose for this.
     */
    CompletableFuture<List<Path>> saveCapture(String chatId, List<byte[]> pictures, Path folder);

    /**
     * Sends a capture of {@code chatId} to {@code to} through the session's uploads: pieces as photos, one long picture as
     * a document (as a photo the network would shrink it to a strip no one can read); a toast says it's going.
     */
    CompletableFuture<Void> sendCapture(String chatId, List<byte[]> pictures, boolean pieces, List<String> to);

    /** A capture's footer, "Captured with Unichat · 28 Dec 2026, 14:05": now, in the core's zone. */
    String captureFooter();

    /** Hears that {@link #going} changed; null stops. */
    void onChanged(@Nullable Runnable listener);
}
