package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import app.unichat.model.Chat;
import app.unichat.model.MediaLibrary;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import app.unichat.ui.SearchFields;
import app.unichat.ui.media.MediaLoading;
import app.unichat.ui.media.MediaTile;
import app.unichat.ui.media.MessageMedia;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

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
    private final TileCache tiles = new TileCache();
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
    @Nullable String chatId() {
        Chat c = chat.get();
        return c == null ? null : c.id();
    }

    /** The core's tab: its notices, favourites and recents (with no search), then its results. */
    private void draw() {
        Picks.MediaTab tab = picks.gifTab(chatId(), search.getText());
        if (tab.equals(drawn)) return;
        drawn = tab;
        tiles.next();
        content.getChildren().clear();
        boolean accepted = tab.accepted();
        TileSections.draw(content.getChildren(), tab, 6, t -> tiles.get(t.a11y() + accepted + t.item().url(), () -> libraryTile(t, accepted)),
                s -> new javafx.scene.layout.Region());
    }

    /** A GIF's tile for the open chat as the core says it (also used by the Favoritos tab). */
    Node libraryTile(Picks.Tile t) {
        return libraryTile(t, accepts());
    }

    /** Its picture as the core says the tile loads it (a provider's preview goes through the media service too, so it's on disk from then on). */
    private Node libraryTile(Picks.Tile t, boolean accepted) {
        MediaLibrary.Item i = t.item();
        ImageView probe = new ImageView();
        Runnable send = () -> send(i);
        StackPane tile = MediaTile.of(probe, TILE_W, TILE_H, "gif-tile", t.a11y(), accepted, send);
        MediaLoading.track(tile, progress -> MessageMedia.loadMedia(svc, probe, picks.tilePicture(i), TILE_W * 2, TILE_H * 2, progress));
        // Favourites keep the provider's address; sending one later downloads it again.
        LibraryMenu.attach(tile, picks, i, this::chatId, new LibraryMenu.Doing(send, svc, null), toast);
        return tile;
    }

    /** The core sends it to the open chat, or says why not. */
    private void send(MediaLibrary.Item item) {
        Chat c = chat.get();
        if (c == null) return;
        var _ = picks.sendGif(c.id(), item);
    }
}
