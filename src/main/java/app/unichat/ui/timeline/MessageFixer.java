package app.unichat.ui.timeline;

import app.unichat.api.Writing;
import app.unichat.model.Message;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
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

    MessageFixer(Writing writing, Supplier<@Nullable String> chatId) {
        this.writing = writing;
        this.chatId = chatId;
    }

    /** Whether message {@code messageId} of the open chat is being corrected now. */
    boolean fixing(String messageId) {
        if (!Objects.equals(shownFor, chatId.get())) heard();
        return fixing.contains(messageId);
    }

    /** Asks the core to correct {@code m}; done once it's edited or left as it was. */
    CompletableFuture<Void> fix(Message m) {
        return writing.fixMessage(m.chatId(), m.id());
    }

    /** Runs on any thread when a correction starts or ends: each message's indicator. */
    void addListener(Runnable r) { listeners.add(r); }

    void removeListener(Runnable r) { listeners.remove(r); }

    /** The core said what it corrects changed (any thread): asked again, and the rows told. */
    void changed() {
        heard();
        for (Runnable r : listeners) r.run();
    }

    private void heard() {
        String chat = chatId.get();
        fixing = Set.copyOf(writing.view(chat).fixing());
        shownFor = chat;
    }
}
