package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import app.unichat.model.Chat;
import app.unichat.model.Gif;
import app.unichat.model.MediaLibrary;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Labels;
import app.unichat.ui.SearchFields;
import app.unichat.ui.media.MediaLoading;
import app.unichat.ui.media.MediaTile;
import app.unichat.ui.media.MessageMedia;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * GIFs tab: search across the providers turned on in Ajustes → GIFs, plus favourite and recent GIFs (shared by every
 * chat). The search, its pause and how long its results stand, whether the chat takes a GIF and sending it are the
 * core's ({@link Picks}); this draws them.
 */
public final class GifGrid extends VBox {
    private static final int TILE_W = 132;
    private static final int TILE_H = 100;

    private final ChatService svc;
    private final Picks picks;
    private final Supplier<@Nullable Chat> chat;
    private final Consumer<String> toast;
    private final TextField search = new TextField();
    private final VBox content = new VBox(10);
    private final TileCache libraryTiles = new TileCache();
    private final TileCache foundTiles = new TileCache();
    /** What's drawn of the results: the same again draws nothing anew. */
    private @Nullable Object drawn;

    public GifGrid(ChatService svc, Picks picks, Supplier<@Nullable Chat> chat, Consumer<String> toast) {
        super(8);
        this.svc = svc;
        this.picks = picks;
        this.chat = chat;
        this.toast = toast;
        getStyleClass().add("gif-grid");
        search.setPromptText(I18n.t("gif.search"));
        search.getStyleClass().addAll("search-field", "gif-search");
        search.setAccessibleText(I18n.t("gif.search"));
        search.setOnAction(e -> picks.searchGifs(search.getText()));
        search.textProperty().addListener((o, a, b) -> picks.searchGifs(b));
        PickNews.listen(picks, () -> {
            if (getScene() != null) draw();
        });
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("side-panel-scroll");
        setVgrow(scroll, javafx.scene.layout.Priority.ALWAYS);
        getChildren().addAll(SearchFields.clearable(search), scroll);
    }

    /** Draws it for the open chat (the tab opened), asking the core for the search shown (its results may still stand). */
    public void refresh() {
        drawn = null;
        picks.searchGifs(search.getText());
        draw();
    }

    /** Whether the open chat takes GIFs, as the core says. */
    boolean accepts() {
        return picks.takes(chatId(), MediaLibrary.Kind.GIF);
    }

    /** The open chat's id, null for none. */
    private @Nullable String chatId() {
        Chat c = chat.get();
        return c == null ? null : c.id();
    }

    /** Notices, favourites and recents (with no search), then the core's results. */
    private void draw() {
        boolean accepted = accepts();
        Picks.Gifs gifs = picks.gifs();
        List<MediaLibrary.Item> favorites = search.getText().isBlank() ? picks.favorites(MediaLibrary.Kind.GIF) : List.of();
        List<MediaLibrary.Item> recents = search.getText().isBlank() ? picks.recents(MediaLibrary.Kind.GIF) : List.of();
        Object now = List.of(accepted, gifs, favorites, recents);
        if (now.equals(drawn)) return;
        drawn = now;
        libraryTiles.next();
        foundTiles.next();
        content.getChildren().clear();
        if (!accepted) content.getChildren().add(Labels.help(I18n.t("gif.networkRefuses")));
        libraryRow(true, favorites, accepted);
        libraryRow(false, recents, accepted);
        if (!gifs.providers()) { // the core's say, never its words compared with the window's
            content.getChildren().add(Labels.help(gifs.notice()));
            return;
        }
        content.getChildren().add(section(gifs.title()));
        if (gifs.searching()) content.getChildren().add(Labels.help(I18n.t("gif.searching")));
        else if (!gifs.notice().isEmpty()) content.getChildren().add(Labels.help(gifs.notice()));
        FlowPane grid = new FlowPane(6, 6);
        for (Gif g : gifs.found()) {
            MediaLibrary.Item item = g.item();
            Runnable send = () -> send(item);
            grid.getChildren().add(foundTiles.get(accepted + g.id(), () -> {
                Node tile = tile(new ImageView(new Image(g.previewUrl(), TILE_W * 2, 0, true, true, true)),
                        g.title().isBlank() ? "GIF" : g.title(), accepted, send);
                // Favourites keep the provider's address; sending one later downloads it again.
                LibraryMenu.attach(tile, picks, item, this::chatId, new LibraryMenu.Doing(send, svc, null), toast);
                return tile;
            }));
        }
        content.getChildren().add(grid);
    }

    private void libraryRow(boolean favorites, List<MediaLibrary.Item> items, boolean accepted) {
        if (items.isEmpty()) return;
        FlowPane grid = new FlowPane(6, 6);
        for (MediaLibrary.Item i : items) {
            String what = I18n.t(favorites ? "library.gifFavorite" : "library.gifRecent");
            grid.getChildren().add(libraryTiles.get(what + accepted + i.url(), () -> libraryTile(i, what, accepted)));
        }
        content.getChildren().addAll(section(I18n.t(favorites ? "library.favorites" : "library.recents")), grid);
    }

    /** A saved GIF's tile for the open chat (also used by the Favoritos tab). */
    Node libraryTile(MediaLibrary.Item i, String what) {
        return libraryTile(i, what, accepts());
    }

    private Node libraryTile(MediaLibrary.Item i, String what, boolean accepted) {
        ImageView probe = new ImageView();
        String preview = Gif.preview(i);
        // A provider's preview, through the media service too, so it's on disk from then on.
        MediaLibrary.Item shown = preview != null && preview.startsWith("http")
                ? new MediaLibrary.Item(MediaLibrary.Kind.STICKER, preview, "image/gif", i.width(), i.height(), null) : i;
        Node tile = tile(probe, what, accepted, () -> send(i));
        if (tile instanceof StackPane box) {
            MediaLoading.track(box, progress -> MessageMedia.loadMedia(svc, probe, MediaItems.message(shown), TILE_W * 2, TILE_H * 2, progress));
        }
        LibraryMenu.attach(tile, picks, i, this::chatId, new LibraryMenu.Doing(() -> send(i), svc, null), toast);
        return tile;
    }

    private Node tile(ImageView view, String what, boolean accepted, Runnable send) {
        return MediaTile.of(view, TILE_W, TILE_H, "gif-tile", I18n.t(accepted ? "library.tileSend" : "library.gifTileRefused", what),
                accepted, send);
    }

    /** The core sends it to the open chat, or says why not. */
    private void send(MediaLibrary.Item item) {
        Chat c = chat.get();
        if (c == null) return;
        var _ = picks.sendGif(c.id(), item);
    }

    private static Label section(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("emoji-category");
        return l;
    }
}
