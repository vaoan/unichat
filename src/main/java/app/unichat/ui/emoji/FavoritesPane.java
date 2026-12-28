package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;

/**
 * Favoritos tab of the side panel: every favourite emoji, sticker and GIF in one place. Clicking uses it (emoji into
 * the text, sticker/GIF to the open chat); right-click takes it out of the favourites.
 */
public final class FavoritesPane extends ScrollPane {
    private final Picks library;
    private final StickerGrid stickers;
    private final GifGrid gifs;
    private final Consumer<String> insertEmoji;
    private final Consumer<String> toast;
    private final VBox content = new VBox(10);
    private final TileCache tiles = new TileCache();

    public FavoritesPane(Picks library, StickerGrid stickers, GifGrid gifs, Consumer<String> insertEmoji, Consumer<String> toast) {
        this.library = library;
        this.stickers = stickers;
        this.gifs = gifs;
        this.insertEmoji = insertEmoji;
        this.toast = toast;
        StickerGrid.setUp(this, content, library, this::refresh);
    }

    /** Draws the core's tab: each kind's favourites, or that there are none yet. */
    public void refresh() {
        tiles.next();
        content.getChildren().clear();
        Picks.MediaTab tab = library.favoritesTab(stickers.chatId());
        // Emoji sit as close as in the picker; stickers and GIFs have room between them.
        TileSections.draw(content.getChildren(), tab, s -> s.id().equals("emoji") ? 2 : 6,
                t -> tiles.get(t.item().kind().name() + t.a11y() + t.item().url(), () -> tile(t)), null);
    }

    private Node tile(Picks.Tile t) {
        return switch (t.item().kind()) {
            case EMOJI -> EmojiPicker.button(t.item().url(), insertEmoji, library, toast);
            case STICKER -> stickers.tile(t);
            case GIF -> gifs.libraryTile(t);
        };
    }
}
