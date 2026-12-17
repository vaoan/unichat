package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.PinnedMessage;
import app.unichat.settings.Settings;
import app.unichat.support.BackgroundWriter;
import app.unichat.support.I18n;
import app.unichat.support.SafeFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The messages pinned in each chat, Unichat's own (no bridge carries pins to its network): {@code pinned-messages.json}
 * in the data folder, travelling to the person's other computers through the vault. Each chat's pins are kept under the
 * key every computer gives it ({@link #keyFor}: its network and the network's id for it), and a message is known by its
 * id here or, pinned on another computer (whose server gives it another id), by when it was sent and what it said
 * ({@link #same}). Each keeps what the message said, so the chat's bar shows it however far back it is. Saved in the
 * background; listeners hear the chat that changed.
 */
public final class PinnedMessages {
    /** How much of a message the bar keeps: one line of it. */
    static final int MAX_PREVIEW = 200;
    /** Pins per chat: the oldest go past this. */
    static final int MAX_PER_CHAT = 50;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static @Nullable PinnedMessages shared;

    private final Path file;
    /** Per chat, newest pin first. */
    private final Map<String, List<PinnedMessage>> pins = new LinkedHashMap<>();
    private final List<Consumer<String>> listeners = new CopyOnWriteArrayList<>();
    private final BackgroundWriter writer;

    PinnedMessages(Path file) {
        this.file = file;
        this.writer = new BackgroundWriter("pinned-messages", this, this::save);
        try {
            if (Files.isRegularFile(file)) read(JSON.readTree(file.toFile()));
        } catch (IOException | RuntimeException e) {
            System.err.println("Pinned messages not read (" + e.getClass().getSimpleName() + "): starting with none");
        }
    }

    public static synchronized PinnedMessages get() {
        if (shared == null) shared = new PinnedMessages(Settings.dataDir().resolve("pinned-messages.json"));
        return shared;
    }

    /** {@code chatId}'s pins, newest first. */
    public synchronized List<PinnedMessage> of(String chatId) {
        return List.copyOf(pins.getOrDefault(chatId, List.of()));
    }

    public synchronized boolean isPinned(String chatId, String messageId) {
        return pins.getOrDefault(chatId, List.of()).stream().anyMatch(p -> p.messageId().equals(messageId));
    }

    /** Whether {@code m} is pinned in {@code chatKey}, here or on another computer. */
    public synchronized boolean isPinned(String chatKey, Message m) {
        return pins.getOrDefault(chatKey, List.of()).stream().anyMatch(p -> same(m, p));
    }

    /**
     * Whether {@code m} is the message {@code pin} is: the same id, or (pinned on another computer, whose server gives
     * it another id) sent at the same moment and saying the same.
     */
    public static boolean same(Message m, PinnedMessage pin) {
        if (m.id().equals(pin.messageId())) return true;
        Instant sent = pin.sentAt();
        return sent != null && sent.equals(m.timestamp()) && oneLine(m.preview()).equals(pin.preview());
    }

    /**
     * The key {@code chat}'s pins are kept under, the same on every computer: its network's ({@link Chat#prefKey}), or
     * its room for a chat with no bridge (as before). Pins kept under its room before are moved there.
     */
    public String keyFor(Chat chat) {
        String key = chat.prefKey();
        // A chat with no bridge has only its room, which is this computer's server's anyway.
        if (key == null || key.equals(chat.id()) || key.equals(ChatKeys.of(null, null, chat.id()))) return chat.id();
        boolean moved;
        synchronized (this) {
            List<PinnedMessage> old = pins.remove(chat.id());
            moved = old != null;
            if (old != null) {
                List<PinnedMessage> list = pins.computeIfAbsent(key, k -> new ArrayList<>());
                for (PinnedMessage p : old) if (list.stream().noneMatch(q -> q.messageId().equals(p.messageId()))) list.add(p);
            }
        }
        if (moved) changed(key);
        return key;
    }

    /** Pins {@code m} in {@code chatId}, first of its pins (pinned again, it moves there). */
    public void pin(String chatId, Message m) {
        String sender = m.outgoing() ? I18n.t("pinned.you") : m.senderName();
        String preview = oneLine(m.preview());
        synchronized (this) {
            List<PinnedMessage> list = pins.computeIfAbsent(chatId, k -> new ArrayList<>());
            list.removeIf(p -> same(m, p));
            list.addFirst(new PinnedMessage(m.id(), sender == null ? "" : sender, preview, m.timestamp(), Instant.now()));
            while (list.size() > MAX_PER_CHAT) list.removeLast();
        }
        changed(chatId);
    }

    /** {@code m} unpinned in {@code chatKey}, wherever it was pinned ({@link #same}). */
    public void unpin(String chatKey, Message m) {
        synchronized (this) {
            List<PinnedMessage> list = pins.get(chatKey);
            if (list == null || !list.removeIf(p -> same(m, p))) return;
            if (list.isEmpty()) pins.remove(chatKey);
        }
        changed(chatKey);
    }

    public void unpin(String chatId, String messageId) {
        synchronized (this) {
            List<PinnedMessage> list = pins.get(chatId);
            if (list == null || !list.removeIf(p -> p.messageId().equals(messageId))) return;
            if (list.isEmpty()) pins.remove(chatId);
        }
        changed(chatId);
    }

    /** Every chat's pins as {@code pinned-messages.json} holds them: what travels to the person's other computers. */
    public byte[] json() {
        ObjectNode root = JSON.createObjectNode();
        synchronized (this) {
            pins.forEach((chat, list) -> {
                ArrayNode a = root.putArray(chat);
                for (PinnedMessage p : list) {
                    ObjectNode o = a.addObject().put("id", p.messageId()).put("sender", p.sender()).put("preview", p.preview());
                    Instant sent = p.sentAt();
                    Instant pinned = p.pinnedAt();
                    if (sent != null) o.put("sentAt", sent.toEpochMilli());
                    if (pinned != null) o.put("pinnedAt", pinned.toEpochMilli());
                }
            });
        }
        try {
            return JSON.writeValueAsBytes(root);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Another computer's pins in place of these (through the person's vault), saved as any change is, and each chat whose
     * pins may differ told. Nothing, or what isn't pins, is no pins.
     */
    public void adopt(byte[] theirs) {
        java.util.Set<String> chats;
        synchronized (this) {
            chats = new java.util.HashSet<>(pins.keySet());
            pins.clear();
            try {
                JsonNode root = theirs.length == 0 ? null : JSON.readTree(theirs);
                if (root != null && root.isObject()) read(root);
            } catch (IOException | RuntimeException e) {
                pins.clear();
                System.err.println("Pinned messages from another computer not read (" + e.getClass().getSimpleName() + "): none");
            }
            chats.addAll(pins.keySet());
        }
        writer.request();
        chats.forEach(c -> listeners.forEach(l -> l.accept(c)));
    }

    public void addListener(Consumer<String> l) { listeners.add(l); }

    public void removeListener(Consumer<String> l) { listeners.remove(l); }

    /** Returns once what was changed so far is on disk (tests, quitting). */
    public void flush() { writer.flush(); }

    private void changed(String chatId) {
        writer.request();
        listeners.forEach(l -> l.accept(chatId));
    }

    private static String oneLine(String text) {
        String s = text == null ? "" : text.strip().replaceAll("\\s+", " ");
        return s.codePointCount(0, s.length()) > MAX_PREVIEW ? s.substring(0, s.offsetByCodePoints(0, MAX_PREVIEW)) + "…" : s;
    }

    private void read(JsonNode root) {
        root.properties().forEach(e -> {
            List<PinnedMessage> list = new ArrayList<>();
            for (JsonNode p : e.getValue()) {
                if (!p.path("id").isTextual()) continue; // not a pin (the file may come from another computer)
                list.add(new PinnedMessage(p.path("id").asText(), p.path("sender").asText(""), p.path("preview").asText(""),
                        instant(p.path("sentAt")), instant(p.path("pinnedAt"))));
            }
            if (!list.isEmpty()) pins.put(e.getKey(), list);
        });
    }

    private static @Nullable Instant instant(JsonNode n) {
        return n.isNumber() ? Instant.ofEpochMilli(n.asLong()) : null;
    }

    private void save() {
        try {
            SafeFile.replace(file, json(), false);
        } catch (IOException e) {
            System.err.println("Pinned messages not saved: " + e.getMessage());
        }
    }
}
