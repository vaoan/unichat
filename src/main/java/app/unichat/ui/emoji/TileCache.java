package app.unichat.ui.emoji;

import app.unichat.api.Picks;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;
import javafx.scene.Node;

/**
 * The tiles of a media grid, kept between rebuilds: changing chats or adding a favourite used to make every sticker load and
 * decode again. {@link #next} starts a rebuild; tiles it doesn't ask for are let go.
 */
final class TileCache {
    private Map<String, Node> previous = new HashMap<>();
    private Map<String, Node> current = new HashMap<>();

    void next() {
        previous = current;
        current = new HashMap<>();
    }

    /**
     * {@code t}'s tile from the last draw ({@code also}: what else the tile shows, such as whether the chat takes it), or
     * a new one. By the core's tile as it is now (its words, item and preview): a favourite whose copy came is another
     * tile ({@code service.picks.MediaTabs}), made again.
     */
    Node get(Picks.Tile t, String also, Supplier<Node> create) {
        return get(String.join("\u0000", also, t.a11y(), t.item().url(), String.valueOf(t.preview())), create);
    }

    private Node get(String key, Supplier<Node> create) {
        Node n = previous.remove(key);
        if (n == null) n = current.get(key);
        if (n == null) n = create.get();
        current.put(key, n);
        return n;
    }
}
