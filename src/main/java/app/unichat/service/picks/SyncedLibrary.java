package app.unichat.service.picks;

import app.unichat.model.MediaLibrary;
import app.unichat.model.MediaLibrary.Item;
import app.unichat.model.MediaLibrary.Kind;
import app.unichat.model.Mxc;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;
import java.util.TreeMap;

/**
 * The media library as the cloud carries it to the person's other computers, one entry per favourite, recent and
 * reaction: each item known as every computer knows it (the bridge's own id of a sticker, else its address), with its
 * place in its list, so a favourite added or taken away on either computer stands, the recents meet in the order last
 * used, and each emoji's count is the one last changed. An item from the account is taken only as the library's
 * own: a sticker or GIF only with a media address, an emoji only as a short text, never another's mark of a copy.
 */
public final class SyncedLibrary {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String FAVORITE = "fav";
    private static final String RECENT = "recent";
    private static final String REACTION = "react";
    /** The longest emoji taken in (a family with skin tones is a few dozen chars). */
    private static final int MAX_EMOJI = 64;

    private final MediaLibrary library;

    public SyncedLibrary(MediaLibrary library) {
        this.library = library;
    }

    /** The entries here, under their keys. */
    public Map<String, JsonNode> here() {
        Map<String, JsonNode> out = new TreeMap<>();
        List<Item> favorites = library.allFavorites();
        for (int i = 0; i < favorites.size(); i++) out.put(key(FAVORITE, favorites.get(i)), placed(favorites.get(i), i));
        Map<Kind, Integer> at = new java.util.EnumMap<>(Kind.class);
        for (Item r : library.allRecents()) out.put(key(RECENT, r), placed(r, at.merge(r.kind(), 1, Integer::sum) - 1));
        int pos = 0;
        for (var e : library.reactions().entrySet()) {
            out.put(key(REACTION, e.getKey()), JSON.createObjectNode().put("n", e.getValue()).put("pos", pos++));
        }
        return out;
    }

    /** The merged entries in place of these; whether anything changed. */
    public boolean adopt(Map<String, @Nullable JsonNode> changes) {
        Map<String, @Nullable JsonNode> all = new TreeMap<>(here());
        all.putAll(changes);
        List<Placed> favorites = new ArrayList<>();
        List<Placed> recents = new ArrayList<>();
        List<Placed> reactions = new ArrayList<>();
        all.forEach((k, v) -> {
            if (v == null) return;
            String[] p = k.split(" ", 2);
            if (p.length < 2) return;
            switch (p[0]) {
                case FAVORITE -> add(favorites, k, v);
                case RECENT -> add(recents, k, v);
                case REACTION -> { if (emoji(p[1]) && v.path("n").isInt() && v.path("n").asInt() > 0) reactions.add(new Placed(k, null, v)); }
                default -> { /* not one of ours */ }
            }
        });
        SequencedMap<String, Integer> counts = new LinkedHashMap<>();
        reactions.stream().sorted(Placed.ORDER).forEach(r -> counts.put(r.key().substring(REACTION.length() + 1), r.value().path("n").asInt()));
        List<Item> favs = favorites.stream().sorted(Placed.ORDER).map(Placed::item).toList();
        List<Item> recent = recents.stream().sorted(Placed.ORDER).map(Placed::item).toList();
        if (favs.equals(library.allFavorites()) && recent.equals(library.allRecents()) && counts.equals(library.reactions())) return false;
        library.adopt(favs, recent, counts);
        return true;
    }

    /** One entry with its place in its list; {@code item} for a favourite or recent. */
    private record Placed(String key, @Nullable Item item, JsonNode value) {
        static final Comparator<Placed> ORDER = Comparator.<Placed>comparingInt(p -> p.value().path("pos").asInt(Integer.MAX_VALUE))
            .thenComparing(Placed::key);
    }

    private static void add(List<Placed> to, String key, JsonNode v) {
        Item i = MediaLibrary.read(v.path("item"));
        if (i != null && ours(i) && key.equals(key(key.substring(0, key.indexOf(' ')), i))) to.add(new Placed(key, i, v));
    }

    /** Whether {@code i} is an item the library takes from elsewhere: no other address than a media one, no copy's mark. */
    private static boolean ours(Item i) {
        if (i.kind() == Kind.EMOJI) return emoji(i.url());
        return Mxc.parse(i.url()) != null && !(i.info() instanceof ObjectNode o && o.has(MediaLibrary.ORIGINAL));
    }

    private static boolean emoji(String s) {
        return !s.isBlank() && s.length() <= MAX_EMOJI && s.codePoints().noneMatch(Character::isISOControl);
    }

    private static ObjectNode placed(Item i, int pos) {
        ObjectNode n = JSON.createObjectNode().put("pos", pos);
        n.set("item", MediaLibrary.json(i));
        return n;
    }

    /** "fav STICKER id:…", "recent GIF url:…", "react 👍": the same item on every computer has one key. */
    private static String key(String list, Item i) {
        String id = MediaLibrary.bridgeId(i);
        return list + " " + i.kind().name() + " " + (id != null ? "id:" + id : "url:" + i.url());
    }

    private static String key(String list, String emoji) {
        return list + " " + emoji;
    }
}
