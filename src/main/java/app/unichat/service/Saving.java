package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.KeptLine;
import app.unichat.model.Message;
import app.unichat.model.SavedText;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Saving a chat's files, links and texts to the person's folders, as the window asks for it: where each chat's things
 * go, saving one link, exploring a chat's past, and the texts the person's computers kept.
 */
public interface Saving {
    /** Saves nothing: until the app sets the real one, and in tests. */
    Saving NONE = new Saving() {
        @Override public Path folder(Chat chat) { return baseFolder(); }
        @Override public Path baseFolder() { return Path.of(System.getProperty("user.home")); }
        @Override public boolean baseChosen() { return false; }
        @Override public boolean hasOwnFolder(String chatId) { return false; }
        @Override public CompletableFuture<Integer> setBase(@Nullable Path folder) { return CompletableFuture.completedFuture(0); }
        @Override public CompletableFuture<Integer> setOwn(Chat chat, @Nullable Path folder) { return CompletableFuture.completedFuture(0); }
        @Override public CompletableFuture<Boolean> saveLink(Message m, String url) { return CompletableFuture.completedFuture(false); }
        @Override public void startNow(String chatId) { /* nothing saves */ }
        @Override public CompletableFuture<List<SavedText>> said(Message m) { return CompletableFuture.completedFuture(List.of()); }
        @Override public CompletableFuture<List<KeptLine>> olderThan(Chat chat, Instant before) { return CompletableFuture.completedFuture(List.of()); }
        @Override public void wroteBefore(String chatId, String sent, String written) { /* nothing kept */ }
        @Override public void addArrivalListener(Runnable r) { /* nothing arrives */ }
        @Override public void removeArrivalListener(Runnable r) { /* nothing was added */ }
        @Override public Exploring exploring(String chatId) { return new Exploring(false, null, false, 0, 0, 0, null); }
        @Override public List<String> exploringChats() { return List.of(); }
        @Override public void addExploringListener(Runnable r) { /* never changes */ }
        @Override public void removeExploringListener(Runnable r) { /* never changes */ }
        @Override public void explore(String chatId) { /* nothing saves */ }
        @Override public void stopExploring(String chatId) { /* nothing going on */ }
    };

    /** Where a chat's things go. */
    Path folder(Chat chat);

    /** The folder every chat's goes under, unless it has its own. */
    Path baseFolder();

    /** Whether the person chose {@link #baseFolder} (else it's the default). */
    boolean baseChosen();

    boolean hasOwnFolder(String chatId);

    /**
     * A new base folder (null: the default), taking along each chat's folder under the old one; gives how many files
     * moved.
     */
    CompletableFuture<Integer> setBase(@Nullable Path folder);

    /** A chat's own folder (null: under the base again), taking along what it saved where it was. */
    CompletableFuture<Integer> setOwn(Chat chat, @Nullable Path folder);

    /** Saves what {@code url} leads to into the chat's folder, as auto-save would, on or off for this chat. */
    CompletableFuture<Boolean> saveLink(Message m, String url);

    /** Turned on just now: from here on, not what was there before. */
    void startNow(String chatId);

    /** Every version of what {@code m} said, as the person's computers kept it, oldest first. */
    CompletableFuture<List<SavedText>> said(Message m);

    /** One version of what a message said as a window shows it: what it is, when and who (the core's words and zone), and its text. */
    record Version(String meta, String text) {}

    /** {@link #said} as a window shows it ({@link SavedVersions}), oldest first. */
    default CompletableFuture<List<Version>> versions(Message m) {
        return said(m).thenApply(SavedVersions::of);
    }

    /** What the person's computers kept of {@code chat} from before {@code before}, oldest first. */
    CompletableFuture<List<KeptLine>> olderThan(Chat chat, Instant before);

    /** {@code written} was corrected by the AI into {@code sent} before it went: both are kept. */
    void wroteBefore(String chatId, String sent, String written);

    /** {@code r} runs (on the cloud's thread) each time other computers' texts arrive, until it's removed. */
    void addArrivalListener(Runnable r);

    void removeArrivalListener(Runnable r);

    /** Where exploring {@code chatId}'s past is. Any thread. */
    Exploring exploring(String chatId);

    /** The chats whose past is being explored now. Any thread. */
    List<String> exploringChats();

    /** Runs on any thread whenever exploring changes. */
    void addExploringListener(Runnable r);

    void removeExploringListener(Runnable r);

    /** Goes back through {@code chatId}'s history to its beginning, saving the kinds chosen of what's still there. */
    void explore(String chatId);

    /** Stops at once: what's downloading is cut and not counted. */
    void stopExploring(String chatId);

    /**
     * Exploring a chat's past, for its options: going on or not, back to when everything was looked at, whether that's
     * the beginning, what this run looked at, saved and found gone, and what it's doing right now (null when not
     * running): without that, "Buscando…" for minutes said nothing.
     */
    record Exploring(boolean running, @Nullable Instant back, boolean start, int saved, int unavailable, int looked,
                            @Nullable Now now) {
        /** One more file saved ({@code ok}) or found gone. */
        public Exploring counted(boolean ok) {
            return new Exploring(running, back, start, saved + (ok ? 1 : 0), unavailable + (ok ? 0 : 1), looked, now);
        }
    }

    /**
     * What exploring is doing: going through a message of {@code at}, downloading {@code what} from it ({@code done} of
     * it, 0 to 1; -1 while unknown), or asking the server for older ones.
     */
    record Now(Doing doing, @Nullable Instant at, @Nullable String what, double done) {
        public Now(Doing doing, @Nullable Instant at, @Nullable String what) {
            this(doing, at, what, -1);
        }
    }

    enum Doing { LOOKING, DOWNLOADING, ASKING_OLDER, STOPPING }
}
