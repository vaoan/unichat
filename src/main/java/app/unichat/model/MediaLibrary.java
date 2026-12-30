package app.unichat.model;

import app.unichat.support.PathParts;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Your favourite and recent emojis, stickers and GIFs, kept in Unichat (not on the server) so they work in every chat
 * of every network that accepts them. Stored as JSON in the data folder; a damaged file starts an empty library.
 */
public final class MediaLibrary {
    /** EMOJI items keep the emoji itself in {@code url}. */
    public enum Kind { STICKER, GIF, EMOJI }

    /** {@code info}: the original event's info (keeps e.g. fi.mau.bridged_sticker so bridges resend the native sticker). */
    public record Item(Kind kind, String url, @Nullable String mime, int width, int height, @Nullable JsonNode info) {}

    /**
     * In the info of a sticker sent as a converted copy (a GIF for Discord, a copy on our server): the item it was made
     * from. Seen back in the chat, the copy is that sticker ({@link #original}), not a new recent.
     */
    public static final String ORIGINAL = "app.unichat.original";

    static final int MAX_RECENTS = 60;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Path file;
    private final List<Item> favorites = new ArrayList<>();
    private final List<Item> recents = new ArrayList<>();
    /** How often each emoji was used to react, most recent first among equals: the quick reactions are the top ones. */
    private final java.util.SequencedMap<String, Integer> reactions = new java.util.LinkedHashMap<>();
    private final List<Runnable> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();
    /**
     * When each favourite was added, each recent last used and each emoji last reacted with ({@link #timeKey}): the
     * order every computer gives them alike ({@code service/picks/SyncedLibrary}), never moved by another item's use.
     */
    private final java.util.Map<String, Long> times = new java.util.HashMap<>();
    private long lastTime;

    public MediaLibrary(Path file) {
        this.file = file;
        load();
    }

    public static Item emoji(String emoji) {
        return new Item(Kind.EMOJI, emoji, null, 0, 0, null);
    }

    /** Runs after every change, on the thread that made it. */
    public void addListener(Runnable r) { listeners.add(r); }

    public void removeListener(Runnable r) { listeners.remove(r); }

    public synchronized List<Item> favorites(Kind k) {
        return favorites.stream().filter(i -> i.kind() == k).toList();
    }

    public synchronized List<Item> recents(Kind k) {
        return recents.stream().filter(i -> i.kind() == k).toList();
    }

    public synchronized boolean isFavorite(String url) {
        return favorites.stream().anyMatch(i -> i.url().equals(url));
    }

    public synchronized boolean isFavorite(Item item) {
        return favorites.stream().anyMatch(i -> same(i, item));
    }

    /** Used or received: moves to the front of its kind's recents (one per sticker, whatever its url; at most 60 per kind). */
    public synchronized void addRecent(Item item) {
        recents.removeIf(i -> same(i, item));
        recents.add(0, item);
        times.put(timeKey(RECENT, item), now());
        int seen = 0;
        for (var it = recents.iterator(); it.hasNext(); ) {
            if (it.next().kind() == item.kind() && ++seen > MAX_RECENTS) it.remove();
        }
        changed();
    }

    public synchronized boolean isRecent(String url) {
        return recents.stream().anyMatch(i -> i.url().equals(url));
    }

    public synchronized boolean isRecent(Item item) {
        return recents.stream().anyMatch(i -> same(i, item));
    }

    /** Takes it out of the recents (it comes back the next time it's used or received). */
    public synchronized void removeRecent(String url) {
        if (recents.removeIf(i -> i.url().equals(url))) changed();
    }

    public synchronized void removeRecent(Item item) {
        if (recents.removeIf(i -> same(i, item))) changed();
    }

    /** A sticker/GIF shown in a chat: added to the recents if it's new, without moving existing ones. */
    public synchronized void rememberSeen(Item item) {
        if (recents.stream().anyMatch(i -> same(i, item))) return;
        addRecent(item);
    }

    /** The person reacted with {@code emoji} (added it, not took it away). */
    public synchronized void reacted(String emoji) {
        int n = reactions.getOrDefault(emoji, 0) + 1;
        reactions.remove(emoji);
        reactions.put(emoji, n); // last in order: the newest wins a tie
        times.put(timeKey(REACTION, emoji), now());
        changed();
    }

    /** The {@code count} emoji most reacted with, most first; {@code usual} fills the places history doesn't yet. */
    public synchronized List<String> mostReacted(int count, List<String> usual) {
        List<String> keys = new ArrayList<>(reactions.keySet());
        java.util.Collections.reverse(keys); // newest first, so a stable sort keeps the newest ahead among equals
        keys.sort((a, b) -> reactions.getOrDefault(b, 0) - reactions.getOrDefault(a, 0)); // keys are its own: never the 0
        List<String> out = new ArrayList<>(keys.subList(0, Math.min(count, keys.size())));
        for (String u : usual) if (out.size() < count && !out.contains(u)) out.add(u);
        return out;
    }

    /** The lists {@link #timeKey} names. */
    public static final String FAVORITE = "fav";
    public static final String RECENT = "recent";
    public static final String REACTION = "react";

    /** {@code i} in {@code list}, as every computer names it: its kind and its bridge's own id, else its address. */
    public static String timeKey(String list, Item i) {
        String id = bridgeId(i);
        return list + " " + i.kind().name() + " " + (id != null ? "id:" + id : "url:" + i.url());
    }

    public static String timeKey(String list, String emoji) {
        return list + " " + emoji;
    }

    /** When what {@code key} names was added, used or reacted with, in milliseconds (0: not in its list). */
    public synchronized long time(String key) {
        return times.getOrDefault(key, 0L);
    }

    /** A moment later than any given before: two changes in one millisecond still keep their order. */
    private long now() {
        lastTime = Math.max(System.currentTimeMillis(), lastTime + 1);
        return lastTime;
    }

    /**
     * The items with no moment yet (a library of before): each its place's, the list's order kept, earlier than any
     * new one. Whether any was given.
     */
    private boolean timed() {
        long base = System.currentTimeMillis() - 1_000_000L;
        boolean any = false;
        for (int i = 0; i < favorites.size(); i++) any |= times.putIfAbsent(timeKey(FAVORITE, favorites.get(i)), base - i) == null;
        for (int i = 0; i < recents.size(); i++) any |= times.putIfAbsent(timeKey(RECENT, recents.get(i)), base - i) == null;
        int at = 0;
        for (String e : reactions.keySet()) any |= times.putIfAbsent(timeKey(REACTION, e), base - reactions.size() + at++) == null;
        return any;
    }

    /** Every favourite, newest first, of every kind. */
    public synchronized List<Item> allFavorites() {
        return List.copyOf(favorites);
    }

    /** Every recent, newest first within each kind. */
    public synchronized List<Item> allRecents() {
        return List.copyOf(recents);
    }

    /** How often each emoji reacted, in their order (the newest last). */
    public synchronized java.util.SequencedMap<String, Integer> reactions() {
        return new java.util.LinkedHashMap<>(reactions);
    }

    /**
     * All of it in place of what's here (another computer's, merged in the cloud): told and saved once, as any change.
     * Each kind keeps its newest {@link #MAX_RECENTS} recents.
     */
    public synchronized void adopt(List<Item> favs, List<Item> recent, java.util.SequencedMap<String, Integer> counts,
                                   java.util.Map<String, Long> when) {
        favorites.clear();
        favorites.addAll(favs);
        recents.clear();
        java.util.Map<Kind, Integer> seen = new java.util.EnumMap<>(Kind.class);
        for (Item i : recent) if (seen.merge(i.kind(), 1, Integer::sum) <= MAX_RECENTS) recents.add(i);
        dropCopies(favorites);
        dropCopies(recents);
        reactions.clear();
        reactions.putAll(counts);
        times.putAll(when);
        when.values().forEach(t -> lastTime = Math.max(lastTime, t));
        changed();
    }

    /** {@code was} becomes {@code now} wherever it is ({@link #replace}). */
    public record Replacement(Item was, Item now) {}

    /** Each one's {@code was} becomes its {@code now} where it stands, in favourites and recents; one change for all. */
    public synchronized void replace(List<Replacement> replacements) {
        boolean any = false;
        for (Replacement r : replacements) {
            boolean inFavorites = replaceIn(favorites, r); // both lists change, whatever the first did
            boolean inRecents = replaceIn(recents, r);
            any |= inFavorites || inRecents;
        }
        if (!any) return;
        dropCopies(favorites);
        dropCopies(recents);
        changed();
    }

    private static boolean replaceIn(List<Item> items, Replacement r) {
        boolean any = false;
        for (int i = 0; i < items.size(); i++) {
            if (same(items.get(i), r.was())) {
                items.set(i, r.now());
                any = true;
            }
        }
        return any;
    }

    /** Adds or removes a favourite; true when it's now a favourite. */
    public synchronized boolean toggleFavorite(Item item) {
        boolean removed = favorites.removeIf(i -> same(i, item));
        if (!removed) {
            favorites.add(0, item);
            times.put(timeKey(FAVORITE, item), now());
        }
        changed();
        return !removed;
    }

    private void load() {
        if (!Files.exists(file)) return;
        try {
            JsonNode root = JSON.readTree(file.toFile());
            for (JsonNode n : root.path("favorites")) if (known(n)) favorites.add(item(n));
            for (JsonNode n : root.path("recents")) if (known(n)) recents.add(item(n));
            root.path("reactions").properties().forEach(f -> reactions.put(f.getKey(), f.getValue().asInt()));
            root.path("times").properties().forEach(f -> { if (f.getValue().canConvertToLong()) times.put(f.getKey(), f.getValue().asLong()); });
            times.values().forEach(t -> lastTime = Math.max(lastTime, t));
            boolean droppedFavorites = dropCopies(favorites); // both lists lose their copies, whatever the first did
            boolean droppedRecents = dropCopies(recents);
            boolean timed = timed();
            if (droppedFavorites || droppedRecents || timed) save();
        } catch (IOException | RuntimeException e) {
            favorites.clear();
            recents.clear();
            reactions.clear();
            times.clear();
        }
    }

    /** Keeps the first of each sticker: lists are newest first. True if any went. */
    private static boolean dropCopies(List<Item> items) {
        List<Item> kept = new ArrayList<>();
        for (Item i : items) if (kept.stream().noneMatch(k -> same(k, i))) kept.add(i);
        boolean dropped = kept.size() < items.size();
        items.clear();
        items.addAll(kept);
        return dropped;
    }

    /**
     * Whether two items are one sticker or GIF: bridges with direct media give the same file another address in each message.
     * The bridge's own id decides when both have one; otherwise the same format, dimensions and bytes (a stored copy has no id).
     */
    static boolean same(Item a, Item b) {
        if (a.kind() != b.kind()) return false;
        if (a.url().equals(b.url())) return true;
        String idA = bridgeId(a);
        String idB = bridgeId(b);
        if (idA != null && idB != null) return idA.equals(idB);
        long size = size(a);
        return size > 0 && size == size(b) && a.width() == b.width() && a.height() == b.height()
                && java.util.Objects.equals(a.mime(), b.mime());
    }

    /** The bridge's own id of the sticker ({@code fi.mau.bridged_sticker}), null when it has none. */
    public static @Nullable String bridgeId(Item i) {
        JsonNode info = i.info();
        JsonNode sticker = info == null ? null : info.get("fi.mau.bridged_sticker");
        return sticker == null ? null : sticker.path("id").asText(null);
    }

    private static long size(Item i) {
        JsonNode info = i.info();
        return info == null ? 0 : info.path("size").asLong(0);
    }

    /** An item of a kind this version doesn't know (written by a newer Unichat) is skipped, not the whole file. */
    private static boolean known(JsonNode n) {
        return java.util.Arrays.stream(Kind.values()).anyMatch(k -> k.name().equals(n.path("kind").asText()));
    }

    private void changed() {
        save();
        for (Runnable r : listeners) r.run();
    }

    private void save() {
        ObjectNode root = JSON.createObjectNode();
        ArrayNode fav = root.putArray("favorites");
        ArrayNode rec = root.putArray("recents");
        favorites.forEach(i -> fav.add(node(i)));
        recents.forEach(i -> rec.add(node(i)));
        ObjectNode react = root.putObject("reactions");
        reactions.forEach(react::put);
        timed();
        java.util.Set<String> held = new java.util.HashSet<>();
        favorites.forEach(i -> held.add(timeKey(FAVORITE, i)));
        recents.forEach(i -> held.add(timeKey(RECENT, i)));
        reactions.keySet().forEach(e -> held.add(timeKey(REACTION, e)));
        times.keySet().retainAll(held); // a moment of what's no longer there goes with it
        ObjectNode at = root.putObject("times");
        new java.util.TreeMap<>(times).forEach(at::put);
        try {
            Files.createDirectories(PathParts.parent(file));
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            JSON.writeValue(tmp.toFile(), root);
            Files.move(tmp, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE); // lesson-ok: atomic-move (model may not use support)
        } catch (IOException e) {
            System.err.println("Could not save the media library: " + e);
        }
    }

    /** {@code i} as the library stores it, to name it in a converted copy's info ({@link #ORIGINAL}). */
    public static ObjectNode json(Item i) {
        ObjectNode n = node(i);
        if (n.get("info") instanceof ObjectNode info) info.remove(ORIGINAL); // the first one, never a chain of copies
        return n;
    }

    /**
     * {@code m}'s sticker or GIF as the library keeps it: one's own sent as a converted copy is the sticker it was made
     * from; what others write there isn't trusted. Only for a message with an address: what's offered for the library
     * ({@code MessageActions}' FAVORITE, "Ver en grande", what the chat shows) has one.
     */
    public static Item of(Message m) {
        Kind kind = m.type() == MessageType.STICKER ? Kind.STICKER : Kind.GIF;
        String url = java.util.Objects.requireNonNull(m.mediaUrl(), "a library item is offered only for a message with an address");
        Item item = new Item(kind, url, m.mimeType(), m.width(), m.height(), m.mediaInfo());
        return m.outgoing() ? original(item) : item;
    }

    /** The item {@code sent} was converted from, when its info names one with a media address; else {@code sent}. */
    public static Item original(Item sent) {
        JsonNode info = sent.info();
        JsonNode o = info == null ? null : info.get(ORIGINAL);
        if (o == null || !o.isObject() || !known(o) || Mxc.parse(o.path("url").asText()) == null) return sent;
        Item i = item(o);
        return i.kind() == sent.kind() ? i : sent;
    }

    /** The item {@code n} names as the library writes one ({@link #json}), or null for one that isn't. */
    public static @Nullable Item read(JsonNode n) {
        return n.isObject() && known(n) && n.path("url").isTextual() ? item(n) : null;
    }

    private static Item item(JsonNode n) {
        return new Item(Kind.valueOf(n.path("kind").asText()), n.path("url").asText(), n.path("mime").asText(null),
                n.path("width").asInt(), n.path("height").asInt(), n.has("info") ? n.get("info") : null);
    }

    private static ObjectNode node(Item i) {
        ObjectNode n = JSON.createObjectNode().put("kind", i.kind().name()).put("url", i.url()).put("mime", i.mime())
                .put("width", i.width()).put("height", i.height());
        JsonNode info = i.info();
        if (info != null) n.set("info", info.deepCopy());
        return n;
    }
}
