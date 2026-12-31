package app.unichat.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Where each chat was left being read as every computer knows it, by key ({@link SyncedScrolls}), and what became here
 * of another computer's: where it was found, where the next window opening it starts, and the one that came while a
 * window told where the chat is read. {@link WindowStates}' part, guarded by its monitor (every call holds it).
 */
final class CarriedPlaces {
    /**
     * Where each chat was left being read, by the key every computer gives it ({@link SyncedScrolls}: its message as
     * they all know it, or its newest), here or on another computer: every one, of chats this computer has (one let go
     * would come back from the account each round and move its chat again).
     */
    private final Map<String, String> byKey = new LinkedHashMap<>();
    /** Where another computer left each chat (a message's id here), by room: the next window opening it starts there, once. */
    private final Map<String, String> leftElsewhere;
    /**
     * Where each chat's place from another computer was found here (a message's id, "" its newest), by room, until the
     * person reads it elsewhere: left there, it's still the other computer's, never sent back as this one's.
     */
    private final Map<String, String> cameAs;
    /** The chats whose place a window is telling ({@link WindowStates#onScrolled}) now. */
    private final Map<String, Integer> telling = new HashMap<>();
    /** By chat, the place that came while a window told it: weighed once the telling ends. */
    private final Map<String, Came> cameWhileTelling = new HashMap<>();
    /** The chats' places here (a message's id by room: {@link WindowStates}'). */
    private final Map<String, String> scrolls;
    private final Predicate<String> showing;

    /** Another computer's place, as {@link #came} takes it. */
    private record Came(String key, @Nullable String was, String place, String messageId) { }

    /** Over {@code scrolls}, never moving a chat {@code showing} says a window shows; {@code kept} chats at most. */
    CarriedPlaces(Map<String, String> scrolls, Predicate<String> showing, int kept) {
        this.scrolls = scrolls;
        this.showing = showing;
        leftElsewhere = app.unichat.support.BoundedMap.byAge(kept);
        cameAs = app.unichat.support.BoundedMap.byAge(kept);
    }

    @Nullable String get(String key) {
        return byKey.get(key);
    }

    Map<String, String> all() {
        return Map.copyOf(byKey);
    }

    /** Keeps {@code place} for {@code key}, the latest last; whether it changed. */
    boolean put(String key, String place) {
        if (place.equals(byKey.get(key))) return false;
        byKey.remove(key);
        byKey.put(key, place);
        return true;
    }

    /** Only the keys of {@code here} keep a place; whether any went. */
    boolean onlyOf(Set<String> here) {
        return byKey.keySet().retainAll(here);
    }

    /**
     * Another computer's {@code place} for {@code key}, {@code chatId} here, found at {@code messageId} ("" its newest),
     * taken only if what's kept is still {@code was}; while a window tells where the chat is read, weighed so once it has
     * told ({@link #toldEnds}). Whether it was taken now.
     */
    boolean came(String key, @Nullable String was, String place, String chatId, String messageId) {
        Came c = new Came(key, was, place, messageId);
        if (telling.containsKey(chatId)) {
            cameWhileTelling.put(chatId, c);
            return false;
        }
        return take(chatId, c);
    }

    private boolean take(String chatId, Came c) {
        if (!Objects.equals(byKey.get(c.key()), c.was())) return false;
        put(c.key(), c.place());
        if (showing.test(chatId)) return true; // never moved under the person's eyes
        scrolls.remove(chatId);
        leftElsewhere.remove(chatId);
        cameAs.put(chatId, c.messageId());
        if (!c.messageId().isEmpty()) {
            scrolls.put(chatId, c.messageId());
            leftElsewhere.put(chatId, c.messageId());
        }
        return true;
    }

    /**
     * A window reads {@code chatId} at {@code messageId}: whether that's to be told, the person's (where another
     * computer's place was found, left as it was, it's still that one's); a telling starts then, ended by {@link #toldEnds}.
     */
    boolean tells(String chatId, String messageId) {
        if (messageId.equals(cameAs.get(chatId))) return false;
        cameAs.remove(chatId);
        telling.merge(chatId, 1, Integer::sum);
        return true;
    }

    /** A telling of {@code chatId} ended: a place that came meanwhile is taken if the tell changed nothing kept; whether it was. */
    boolean toldEnds(String chatId) {
        telling.computeIfPresent(chatId, (k, n) -> n == 1 ? null : n - 1);
        Came c = telling.containsKey(chatId) ? null : cameWhileTelling.remove(chatId);
        return c != null && take(chatId, c);
    }

    /** Where another computer left {@code chatId}, for the window opening it now, once; null for nowhere. */
    @Nullable String openedAt(String chatId) {
        return leftElsewhere.remove(chatId);
    }

    /** {@code chatId} read here: where another computer left it goes; whether there was one. */
    boolean readHere(String chatId) {
        return leftElsewhere.remove(chatId) != null;
    }

    void gone(String chatId) {
        leftElsewhere.remove(chatId);
        cameAs.remove(chatId);
    }

    void clear() {
        byKey.clear();
        leftElsewhere.clear();
        cameAs.clear();
    }

    /** What {@code root} kept of these (anything that isn't text left out; "" kept where it means a chat's newest). */
    void read(JsonNode root) {
        texts(root.path("placesByKey"), byKey, false);
        texts(root.path("came"), leftElsewhere, false);
        texts(root.path("cameAs"), cameAs, true);
    }

    void write(ObjectNode root) {
        ObjectNode k = root.putObject("placesByKey");
        byKey.forEach(k::put);
        ObjectNode c = root.putObject("came");
        leftElsewhere.forEach(c::put);
        ObjectNode a = root.putObject("cameAs");
        cameAs.forEach(a::put);
    }

    /** {@code n}'s fields that are text into {@code to}, in their order ({@code empty}: "" too); anything else is left out. */
    static void texts(JsonNode n, Map<String, String> to, boolean empty) {
        n.properties().forEach(e -> {
            JsonNode v = e.getValue();
            if (v.isTextual() && (empty || !v.asText().isEmpty())) to.put(e.getKey(), v.asText());
        });
    }
}
