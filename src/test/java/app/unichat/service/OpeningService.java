package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Network;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A {@link ListedService} that records what the core asks of it when a window opens and reads (each a line: "read !a",
 * "join !c", "loadAll !s", "names !s", "add g1", "archiveOpen true", "archivedOpened !a", "openChat !a"), whose joins and
 * servers added wait for the test to finish them.
 */
public class OpeningService extends ListedService {
    private final List<String> calls = new CopyOnWriteArrayList<>();
    private final List<CompletableFuture<Void>> joins = new CopyOnWriteArrayList<>();
    private final List<CompletableFuture<Void>> adds = new CopyOnWriteArrayList<>();

    /** The {@code i}th join asked, for the test to finish. */
    public CompletableFuture<Void> joinAsked(int i) { return joins.get(i); }

    /** The {@code i}th server added, for the test to finish. */
    public CompletableFuture<Void> addAsked(int i) { return adds.get(i); }

    /** Forgets what was asked so far. */
    public void forgetCalls() { calls.clear(); }

    @Override public void markRead(String chatId) {
        calls.add("read " + chatId);
        super.markRead(chatId);
    }

    @Override public CompletableFuture<Void> joinChat(String roomId) {
        calls.add("join " + roomId);
        CompletableFuture<Void> f = new CompletableFuture<>();
        joins.add(f);
        return f;
    }

    @Override public CompletableFuture<Void> loadAllChannels(String spaceId) {
        calls.add("loadAll " + spaceId);
        return CompletableFuture.completedFuture(null);
    }

    private final java.util.Map<String, java.util.Map<String, String>> names = new java.util.concurrent.ConcurrentHashMap<>();

    /** Server {@code spaceId}'s hierarchy names {@code channels} (room id to name), as the bridge would. */
    public void names(String spaceId, java.util.Map<String, String> channels) { names.put(spaceId, channels); }

    @Override public CompletableFuture<java.util.Map<String, String>> spaceNames(String spaceId) {
        calls.add("names " + spaceId);
        return CompletableFuture.completedFuture(names.getOrDefault(spaceId, java.util.Map.of()));
    }

    @Override public CompletableFuture<Void> addGroup(Network network, String offerId) {
        calls.add("add " + offerId);
        CompletableFuture<Void> f = new CompletableFuture<>();
        adds.add(f);
        return f;
    }

    @Override public void setArchiveOpen(boolean open) { calls.add("archiveOpen " + open); }

    @Override public void archivedChatOpened(String chatId) { calls.add("archivedOpened " + chatId); }

    @Override public void setOpenChat(String chatId) { calls.add("openChat " + chatId); }

    private final List<Listener> heard = new CopyOnWriteArrayList<>();
    private volatile Runnable onChatsAsked = () -> { };

    @Override public void addListener(Listener l) {
        heard.add(l);
        super.addListener(l);
    }

    @Override public void removeListener(Listener l) {
        heard.remove(l);
        super.removeListener(l);
    }

    /** How many listeners the session has now. */
    public int listening() { return heard.size(); }

    /** The next time the session's chats are asked for, {@code r} runs first (something else happening meanwhile). */
    public void whenChatsAsked(Runnable r) { onChatsAsked = r; }

    @Override public List<Chat> chats() {
        Runnable r = onChatsAsked;
        onChatsAsked = () -> { };
        r.run();
        return super.chats();
    }

    private final java.util.Map<String, Runnable> onChatLooked = new java.util.concurrent.ConcurrentHashMap<>();

    /** The next time chat {@code id} is looked up, {@code r} runs first (something else happening between a look and what follows). */
    public void whenChatLooked(String id, Runnable r) { onChatLooked.put(id, r); }

    @Override public @org.jspecify.annotations.Nullable Chat chat(String chatId) {
        Runnable r = onChatLooked.remove(chatId);
        if (r != null) r.run();
        return super.chat(chatId);
    }

    /** What was asked that starts with {@code what}. */
    public List<String> calls(String what) {
        return calls.stream().filter(a -> a.startsWith(what)).toList();
    }

    /** An unread chat of {@code n}. */
    public static Chat unread(String id, Network n, String title) {
        Chat c = chat(id, n, title, java.time.Instant.parse("2030-03-04T12:00:00Z"));
        c.setUnreadCount(2);
        return c;
    }
}
