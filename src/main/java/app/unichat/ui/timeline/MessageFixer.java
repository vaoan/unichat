package app.unichat.ui.timeline;

import app.unichat.api.Writing;
import app.unichat.model.Message;
import app.unichat.ui.FxAsk;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * "Corregir con IA" as this window draws it: which of the open chat's messages the core is correcting now (each row says
 * so) and asking it to correct one. The correcting is the core's ({@link Writing#fixMessage}); this only remembers what
 * it last said, so each row asks nothing over the wire.
 */
final class MessageFixer {
    private final Writing writing;
    private final Supplier<@Nullable String> chatId;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    /** The chat the ids below are of, and the ids. */
    private volatile @Nullable String shownFor;
    private volatile Set<String> fixing = Set.of();
    /** The chat last asked about off the UI thread, and that ask's number: only the latest's answer is kept. */
    private volatile @Nullable String askedFor;
    private final AtomicLong asks = new AtomicLong();

    MessageFixer(Writing writing, Supplier<@Nullable String> chatId) {
        this.writing = writing;
        this.chatId = chatId;
    }

    /**
     * Whether message {@code messageId} of the open chat is being corrected now, as last heard: a chat not heard of yet
     * is asked off the UI thread, and its rows told when it answers (asking here, while each row is drawn, waited on the
     * core, 2026-12-30).
     */
    boolean fixing(String messageId) {
        String chat = chatId.get();
        if (!Objects.equals(shownFor, chat)) {
            if (!Objects.equals(askedFor, chat)) ask(chat);
            return false;
        }
        return fixing.contains(messageId);
    }

    /** Asks the core to correct {@code m}; done once it's edited or left as it was. */
    CompletableFuture<Void> fix(Message m) {
        return writing.fixMessage(m.chatId(), m.id());
    }

    /** Runs on any thread when a correction starts or ends: each message's indicator. */
    void addListener(Runnable r) { listeners.add(r); }

    void removeListener(Runnable r) { listeners.remove(r); }

    /** The core said what it corrects changed (any thread, never the UI's): asked again, and the rows told. */
    void changed() {
        String chat = chatId.get();
        long n = asks.incrementAndGet();
        askedFor = chat;
        Set<String> ids = Set.copyOf(writing.view(chat).fixing());
        heard(n, chat, ids);
    }

    private void ask(@Nullable String chat) {
        long n = asks.incrementAndGet();
        askedFor = chat;
        FxAsk.then(() -> Set.copyOf(writing.view(chat).fixing()), ids -> heard(n, chat, ids),
                e -> System.err.println("What the AI corrects wasn't had from the core: " + e)); // asked again when it tells
    }

    /** Ask {@code n}'s answer: kept, and the rows told, while it's the latest. */
    private void heard(long n, @Nullable String chat, Set<String> ids) {
        synchronized (this) {
            if (n != asks.get()) return;
            fixing = ids;
            shownFor = chat;
        }
        for (Runnable r : listeners) r.run();
    }
}
