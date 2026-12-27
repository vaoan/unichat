package app.unichat.service;

import app.unichat.Present;
import app.unichat.model.Chat;
import app.unichat.model.Member;
import app.unichat.model.Message;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * The demo with nobody acting on their own and no pauses: the test plays the others in the chat (writing, typing, the
 * history the server still has) and decides when pictures and files finish downloading.
 */
public class ScriptedChatService extends MockChatService {
    private final Map<String, Integer> olderToLoad = new ConcurrentHashMap<>();
    private volatile CompletableFuture<Void> downloads = CompletableFuture.completedFuture(null);

    @SuppressWarnings("this-escape") // turns the demo's own replies and pauses off, before any test drives it
    public ScriptedChatService() {
        noAutoReplies();
        skipDemoPauses();
    }

    /** A reminder on {@code chatId} comes due now, as the demo's clock would make it (the demo isn't started in tests). */
    public CompletableFuture<Void> remindNow(String chatId) {
        return setReminder(chatId, Instant.now()).thenRun(this::checkReminders);
    }

    /** Someone else in {@code chatId} writes {@code text}, as if it arrived from the network. */
    public void receive(String chatId, String text) {
        incoming(Present.of(chats.get(chatId)), someoneElse(chatId), text, true);
    }

    /** Someone else in {@code chatId} sends a message {@code fill} makes (a photo, a sticker, a file…); its id. */
    public String receive(String chatId, Consumer<Message> fill) {
        Member from = someoneElse(chatId);
        Message m = new Message(UUID.randomUUID().toString(), chatId, from.id(), from.displayName(), false, Instant.now());
        fill.accept(m);
        append(Present.of(chats.get(chatId)), m);
        return m.id();
    }

    /**
     * Downloads wait from now on, until the returned gate says how they end: what's asked meanwhile shows as it does on
     * a slow connection, and the test then sees it arrive (or fail).
     */
    public Gate holdDownloads() {
        CompletableFuture<Void> gate = new CompletableFuture<>();
        downloads = gate;
        progress.clear();
        return new Gate(gate, progress);
    }

    /** Who listens to the held downloads' progress. */
    private final List<java.util.function.DoubleConsumer> progress = new java.util.concurrent.CopyOnWriteArrayList<>();

    /** Ends the downloads held by {@link #holdDownloads}, or says how far they got meanwhile. */
    public static final class Gate {
        private final CompletableFuture<Void> ends;
        private final List<java.util.function.DoubleConsumer> listeners;

        private Gate(CompletableFuture<Void> gate, List<java.util.function.DoubleConsumer> listeners) {
            this.ends = gate;
            this.listeners = listeners;
        }

        public void release() { ends.complete(null); }

        public void fail() { ends.completeExceptionally(new java.io.IOException("download failed (test)")); }

        /** The held downloads have {@code fraction} of their file (0 to 1). */
        public void report(double fraction) { listeners.forEach(l -> l.accept(fraction)); }
    }

    @Override
    public CompletableFuture<Path> media(@Nullable String url, int width, int height, java.util.function.DoubleConsumer listener) {
        if (!downloads.isDone()) progress.add(listener);
        return media(url, width, height);
    }

    @Override
    public CompletableFuture<Path> media(@Nullable String url, int width, int height) {
        CompletableFuture<Void> gate = downloads;
        return gate.isDone() && !gate.isCompletedExceptionally() ? super.media(url, width, height)
                : gate.thenCompose(x -> super.media(url, width, height));
    }

    /** Someone else in {@code chatId} starts or stops writing. */
    public void othersTyping(String chatId, boolean typing) {
        setTyping(Present.of(chats.get(chatId)), someoneElse(chatId), typing);
    }

    /** Message {@code id} now says {@code text}, whoever wrote it (an answer streaming in). */
    public void rewrite(String chatId, String id, String text) {
        rewrite(chatId, id, m -> m.setBody(text));
    }

    /** Message {@code id} changed by {@code change}, whoever wrote it (an embed or a link preview arriving later). */
    public void rewrite(String chatId, String id, Consumer<Message> change) {
        for (Message m : messages(chatId)) {
            if (m.id().equals(id)) change.accept(m);
        }
        fireMessages(chatId);
    }

    /**
     * The next history load of {@code chatId} brings {@code count} older messages, of a few lines each, once the
     * returned gate lets it through: the test sees it asked for ({@link #historyAsked}), then decides when it comes.
     */
    public Gate olderToLoad(String chatId, int count) {
        CompletableFuture<Void> gate = new CompletableFuture<>();
        olderToLoad.put(chatId, count);
        history = gate;
        return new Gate(gate, List.of());
    }

    /** Whether the window asked {@code chatId}'s history since {@link #olderToLoad}. */
    public boolean historyAsked(String chatId) {
        return asked.contains(chatId);
    }

    private volatile CompletableFuture<Void> history = CompletableFuture.completedFuture(null);
    private final java.util.Set<String> asked = ConcurrentHashMap.newKeySet();

    /** Messages taken out of a chat, oldest first, that come back {@link #PAGE} at a time as its history loads. */
    private final Map<String, List<Message>> heldBack = new ConcurrentHashMap<>();
    static final int PAGE = 10;

    /**
     * The {@code count} oldest messages of {@code chatId} aren't loaded yet: each history load brings back the newest
     * {@link #PAGE} of them, as a server's history would. Their ids stay as they were.
     */
    public void holdBack(String chatId, int count) {
        List<Message> list = Present.of(messages.get(chatId));
        synchronized (list) {
            List<Message> oldest = new ArrayList<>(list.subList(0, count));
            list.subList(0, count).clear();
            heldBack.put(chatId, oldest);
        }
        fireMessages(chatId);
    }

    private volatile boolean quietHistory;

    /** History loads answer without a word of the messages they brought, as an answer can come before its event does. */
    public void quietHistory() {
        quietHistory = true;
    }

    @Override
    public CompletableFuture<Boolean> loadOlder(String chatId) {
        requests.merge(chatId, 1, Integer::sum);
        if (failNext.remove(chatId)) return CompletableFuture.failedFuture(new java.io.IOException("history failed (test)"));
        List<Message> held = heldBack.get(chatId);
        if (held != null && !held.isEmpty()) {
            List<Message> list = Present.of(messages.get(chatId));
            synchronized (list) {
                List<Message> page = new ArrayList<>(held.subList(Math.max(0, held.size() - PAGE), held.size()));
                held.subList(Math.max(0, held.size() - PAGE), held.size()).clear();
                list.addAll(0, page);
            }
            if (!quietHistory) fireMessages(chatId);
            return CompletableFuture.completedFuture(!held.isEmpty());
        }
        Integer count = olderToLoad.remove(chatId);
        if (count == null) return CompletableFuture.completedFuture(false);
        asked.add(chatId);
        return history.handle((x, failed) -> {
            if (failed != null) { // still there to load, as a server's history is after a failed request
                olderToLoad.putIfAbsent(chatId, count);
                throw new java.util.concurrent.CompletionException(failed);
            }
            prepend(chatId, count);
            return true;
        });
    }

    private final Map<String, Integer> requests = new ConcurrentHashMap<>();
    private final java.util.Set<String> failNext = ConcurrentHashMap.newKeySet();

    /** How many times the window asked {@code chatId}'s history, whatever came of it. */
    public int historyRequests(String chatId) {
        return requests.getOrDefault(chatId, 0);
    }

    /** The next history load of {@code chatId} fails at once; what's held back stays held for the one after. */
    public void failNextHistory(String chatId) {
        failNext.add(chatId);
    }

    /** What's held back or scripted to load is the history still to come. */
    @Override
    public boolean hasOlder(String chatId) {
        List<Message> held = heldBack.get(chatId);
        return (held != null && !held.isEmpty()) || olderToLoad.containsKey(chatId);
    }

    private void prepend(String chatId, int count) {
        List<Message> list = Present.of(messages.get(chatId));
        Member from = someoneElse(chatId);
        synchronized (list) {
            Instant first = list.isEmpty() ? Instant.now() : list.getFirst().timestamp();
            List<Message> older = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                Message m = new Message(UUID.randomUUID().toString(), chatId, from.id(), from.displayName(), false,
                        first.minusSeconds(60L * (count - i)));
                m.setBody("Antiguo " + i + "\n".repeat(i % 3) + "más");
                older.add(m);
            }
            list.addAll(0, older);
        }
        fireMessages(chatId);
    }

    private Member someoneElse(String chatId) {
        Chat chat = Present.of(chats.get(chatId));
        return chat.members().stream().filter(mb -> !mb.id().equals(ME)).findFirst().orElseThrow();
    }
}
