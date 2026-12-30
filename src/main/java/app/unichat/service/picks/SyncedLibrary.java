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
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;
import java.util.TreeMap;

/**
 * The media library as the cloud carries it to the person's other computers, one entry per favourite, recent and
 * reaction, each under the name every computer gives it ({@link MediaLibrary#timeKey}) with the moment it was added or
 * last used: so a favourite added or taken away on either computer stands, the recents meet in the order last used, each
 * emoji's count is the one last changed, and using one item never changes another's entry. What comes from the account
 * is anyone's to write: a sticker or GIF only with a media address, an emoji only as a short text, and of its info only
 * what describes the file and the bridge's own sticker ({@link #cleaned}), never another's mark of a copy.
 */
public final class SyncedLibrary {
    private static final ObjectMapper JSON = new ObjectMapper();
    /** The longest emoji taken in (a family with skin tones is a few dozen chars). */
    private static final int MAX_EMOJI = 64;
    /** The longest text kept of an item's info (a type, a bridge's id, a pack's address). */
    private static final int MAX_TEXT = 512;
    private static final String BRIDGED = "fi.mau.bridged_sticker";
    private static final String AT = "at";

    private final MediaLibrary library;

    public SyncedLibrary(MediaLibrary library) {
        this.library = library;
    }

    /** The entries here, under their keys. */
    public Map<String, JsonNode> here() {
        Map<String, JsonNode> out = new TreeMap<>();
        for (Item i : library.allFavorites()) put(out, MediaLibrary.timeKey(MediaLibrary.FAVORITE, i), i);
        for (Item i : library.allRecents()) put(out, MediaLibrary.timeKey(MediaLibrary.RECENT, i), i);
        library.reactions().forEach((emoji, n) -> {
            String key = MediaLibrary.timeKey(MediaLibrary.REACTION, emoji);
            out.put(key, JSON.createObjectNode().put("n", n).put(AT, library.time(key)));
        });
        return out;
    }

    private void put(Map<String, JsonNode> out, String key, Item i) {
        ObjectNode n = JSON.createObjectNode().put(AT, library.time(key));
        n.set("item", MediaLibrary.json(cleaned(i)));
        out.put(key, n);
    }

    /** The merged entries in place of these; whether anything changed. An item that didn't change here stays as it is. */
    public boolean adopt(Map<String, @Nullable JsonNode> changes) {
        Map<String, Item> mine = new HashMap<>();
        for (Item i : library.allFavorites()) mine.put(MediaLibrary.timeKey(MediaLibrary.FAVORITE, i), i);
        for (Item i : library.allRecents()) mine.put(MediaLibrary.timeKey(MediaLibrary.RECENT, i), i);
        Map<String, @Nullable JsonNode> all = new TreeMap<>(here());
        all.putAll(changes);
        List<Placed> favorites = new ArrayList<>();
        List<Placed> recents = new ArrayList<>();
        List<Placed> reactions = new ArrayList<>();
        Map<String, Long> times = new HashMap<>();
        all.forEach((k, v) -> {
            if (v == null || !v.path(AT).canConvertToLong()) return;
            Item i = changes.containsKey(k) ? taken(k, v) : mine.get(k);
            if (k.startsWith(MediaLibrary.FAVORITE + " ") && i != null) favorites.add(new Placed(k, i, v.path(AT).asLong()));
            else if (k.startsWith(MediaLibrary.RECENT + " ") && i != null) recents.add(new Placed(k, i, v.path(AT).asLong()));
            else if (k.startsWith(MediaLibrary.REACTION + " ") && emoji(k.substring(MediaLibrary.REACTION.length() + 1))
                    && v.path("n").isInt() && v.path("n").asInt() > 0) {
                reactions.add(new Placed(k, null, v.path(AT).asLong()));
            } else {
                return;
            }
            times.put(k, v.path(AT).asLong());
        });
        List<Item> favs = favorites.stream().sorted(Placed.NEWEST).map(Placed::item).toList();
        List<Item> recent = recents.stream().sorted(Placed.NEWEST).map(Placed::item).toList();
        SequencedMap<String, Integer> counts = new LinkedHashMap<>();
        reactions.stream().sorted(Placed.NEWEST.reversed()).forEach(r -> // the newest last, as the library keeps them
            counts.put(r.key().substring(MediaLibrary.REACTION.length() + 1), java.util.Objects.requireNonNull(all.get(r.key())).path("n").asInt()));
        if (favs.equals(library.allFavorites()) && recent.equals(library.allRecents()) && counts.equals(library.reactions())
                && times.entrySet().stream().allMatch(e -> library.time(e.getKey()) == e.getValue())) {
            return false;
        }
        library.adopt(favs, recent, counts, times);
        return true;
    }

    /** One item or emoji with its moment; the newest first. */
    private record Placed(String key, @Nullable Item item, long at) {
        static final Comparator<Placed> NEWEST = Comparator.comparingLong(Placed::at).reversed().thenComparing(Placed::key);
    }

    /** The item an entry from the account names, cleaned; null for one that isn't the library's or isn't under its own key. */
    private static @Nullable Item taken(String key, JsonNode v) {
        Item i = MediaLibrary.read(v.path("item"));
        if (i == null || !ours(i)) return null;
        Item clean = cleaned(i);
        return key.equals(MediaLibrary.timeKey(key.substring(0, key.indexOf(' ')), clean)) ? clean : null;
    }

    /** Whether {@code i} is an item the library takes from elsewhere: no other address than a media one, no copy's mark. */
    private static boolean ours(Item i) {
        if (i.kind() == Kind.EMOJI) return emoji(i.url());
        return Mxc.parse(i.url()) != null && !(i.info() instanceof ObjectNode o && o.has(MediaLibrary.ORIGINAL));
    }

    /**
     * {@code i} with only what describes its file (its type, size, width and height, a GIF's still preview when it's a
     * media address) and the bridge's own sticker (its texts only): nothing else of an info goes on to a chat when sent.
     */
    static Item cleaned(Item i) {
        if (!(i.info() instanceof ObjectNode info)) return new Item(i.kind(), i.url(), text(i.mime()), i.width(), i.height(), null);
        ObjectNode out = JSON.createObjectNode();
        String mime = text(info.path("mimetype").asText(null));
        if (mime != null) out.put("mimetype", mime);
        for (String n : List.of("w", "h", "size")) if (info.path(n).canConvertToLong()) out.put(n, info.path(n).asLong());
        if (Mxc.parse(info.path("preview").asText(null)) != null) out.put("preview", info.path("preview").asText());
        if (info.get(BRIDGED) instanceof ObjectNode bridged) {
            ObjectNode b = out.putObject(BRIDGED);
            bridged.properties().forEach(e -> {
                if (e.getKey().length() > MAX_EMOJI) return;
                if (e.getValue().isIntegralNumber()) b.put(e.getKey(), e.getValue().asLong());
                String t = e.getValue().isTextual() ? text(e.getValue().asText()) : null;
                if (t != null) b.put(e.getKey(), t);
            });
        }
        return new Item(i.kind(), i.url(), text(i.mime()), i.width(), i.height(), out);
    }

    private static @Nullable String text(@Nullable String s) {
        return s == null || s.length() > MAX_TEXT ? null : s;
    }

    private static boolean emoji(String s) {
        return !s.isBlank() && s.length() <= MAX_EMOJI && s.codePoints().noneMatch(Character::isISOControl);
    }
}
