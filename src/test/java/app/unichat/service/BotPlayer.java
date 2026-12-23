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
    volatile boolean sendFails;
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
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletableFuture<Void> sendText(String chatId, String text, @Nullable String replyToId) {
        if (sendFails) return CompletableFuture.failedFuture(new java.io.IOException("offline"));
        if (chatId.equals(bot())) sent.add(text);
        return CompletableFuture.completedFuture(null);
    }
}
