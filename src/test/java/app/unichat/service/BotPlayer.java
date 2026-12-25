package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Member;
import app.unichat.model.Message;
import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/** The demo with the test playing a network's bridge bot: what it says and when, and what it was asked. */
public final class BotPlayer extends ScriptedChatService {
    private final List<String> sent = new CopyOnWriteArrayList<>();

    /** What the person sent the bot, in order. */
    public List<String> sent() { return List.copyOf(sent); }
    final AtomicInteger added = new AtomicInteger();
    final AtomicInteger cancels = new AtomicInteger();
    public volatile boolean sendFails;
    /** Runs as a message is sent, before its send is done: the bot may answer that soon. */
    volatile java.util.function.Consumer<String> onSend = text -> { };
    /** When set, a send to the bot is done only once this is. */
    public volatile @Nullable CompletableFuture<Void> sendHeld;
    /** The bridge's logins, as the bot leaves them. */
    final List<app.unichat.model.Account> logins = new CopyOnWriteArrayList<>();
    /** The logins Unichat logged out, in order. */
    final List<app.unichat.model.Account> disconnected = new CopyOnWriteArrayList<>();
    /** Sends and cancels, in the order they reached the bridge. */
    final List<String> reached = new CopyOnWriteArrayList<>();
    volatile boolean addFails;
    volatile @Nullable CompletableFuture<String> held;
    private final Network network;

    public BotPlayer(Network network) {
        this.network = network;
    }

    /** The bot's chat. */
    public String bot() {
        return chats.computeIfAbsent("!bot-" + network.name().toLowerCase(java.util.Locale.ROOT) + ":demo", id -> {
            Chat chat = new Chat(id);
            chat.setNetwork(network);
            chat.setTitle(network.displayName() + " bridge bot");
            chat.setBridgeBot(true);
            chat.setMembers(List.of(new Member("@bot:demo", network.displayName() + " bridge bot", null)));
            messages.put(id, new ArrayList<>());
            return chat;
        }).id();
    }

    void botSays(Instant at, String text) {
        botSends(at, m -> m.setBody(text));
    }

    void botSends(Instant at, java.util.function.Consumer<Message> fill) {
        Message m = new Message(UUID.randomUUID().toString(), bot(), "@bot:demo", network.displayName() + " bridge bot", false, at);
        fill.accept(m);
        append(app.unichat.Present.of(chats.get(bot())), m);
    }

    /** The bridge has one more login: every listener hears it. */
    void signsIn(app.unichat.model.Account a) {
        logins.add(a);
        fireAccounts();
    }

    @Override public List<app.unichat.model.Account> accounts() { return List.copyOf(logins); }

    /** Run once, as the next listener is added, before it is: the person may leave in between. */
    volatile @Nullable Runnable beforeNextListener;
    /** The listeners added and not removed. */
    final java.util.Set<Listener> listening = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @Override
    public void addListener(Listener l) {
        Runnable r = beforeNextListener;
        beforeNextListener = null;
        if (r != null) r.run();
        listening.add(l);
        super.addListener(l);
    }

    @Override
    public void removeListener(Listener l) {
        listening.remove(l);
        super.removeListener(l);
    }

    /** Run once, after the next read of a chat's messages and before the read returns: the bot may speak in between. */
    volatile @Nullable Runnable afterNextRead;

    @Override
    public List<Message> messages(String chatId) {
        List<Message> got = super.messages(chatId);
        Runnable r = afterNextRead;
        afterNextRead = null;
        if (r != null) r.run();
        return got;
    }

    @Override
    public CompletableFuture<Void> disconnectAccount(app.unichat.model.Account a) {
        disconnected.add(a);
        logins.remove(a);
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<String> addAccount(Network n) {
        added.incrementAndGet();
        if (addFails) return CompletableFuture.failedFuture(new java.io.IOException("bridge offline"));
        CompletableFuture<String> wait = held;
        return wait != null ? wait : CompletableFuture.completedFuture(bot());
    }

    @Override
    public CompletableFuture<Void> cancelLogin(Network n, String botChatId) {
        cancels.incrementAndGet();
        reached.add("cancel");
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<Void> sendText(String chatId, String text, @Nullable String replyToId) {
        if (sendFails) return CompletableFuture.failedFuture(new java.io.IOException("offline"));
        if (chatId.equals(bot())) sent.add(text);
        onSend.accept(text);
        CompletableFuture<Void> until = sendHeld;
        if (until == null) {
            reached.add("send");
            return CompletableFuture.completedFuture(null);
        }
        return until.thenRun(() -> reached.add("send"));
    }
}
