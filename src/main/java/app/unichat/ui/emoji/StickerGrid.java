package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import app.unichat.model.Chat;
import app.unichat.model.MediaLibrary;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Icons;
import app.unichat.ui.SearchFields;
import app.unichat.ui.media.MediaLoading;
import app.unichat.ui.media.MediaTile;
import app.unichat.ui.media.TilePreview;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Stickers tab of the side panel: your favourite and recent stickers (shared by every chat and network), the sets, and a
 * search on top. What it offers, finds and whether the chat takes a sticker are the core's ({@link Picks}); a sticker
 * the chat refuses is said, never sent.
 */
public final class StickerGrid extends ScrollPane {
    private static final int TILE = 76;

    private final ChatService svc;
    private final Picks picks;
    private final Supplier<@Nullable Chat> chat;
    private final Consumer<String> toast;
    private final VBox content = new VBox(10);
    private final TileCache tiles = new TileCache();
    final StickerSetSection sets;
    /** On top, kept across redraws (the focus stays in it while typing): a word or an emoji finds stickers. */
    private final TextField search = new TextField();
    private final Node searchBox;
    public StickerGrid(ChatService svc, Picks picks, Supplier<@Nullable Chat> chat, Consumer<String> toast) {
        this.svc = svc;
        this.picks = picks;
        this.chat = chat;
        this.toast = toast;
        this.sets = new StickerSetSection(picks, this::refresh);
        search.setPromptText(I18n.t("sticker.search"));
        search.setAccessibleText(I18n.t("sticker.search"));
        search.getStyleClass().add("emoji-search");
        search.textProperty().addListener(o -> refresh());
        searchBox = SearchFields.clearable(search);
        content.getChildren().add(searchBox);
        setUp(this, content, picks, this::refresh);
    }

    /** The look of a media tab; a favourite added or removed anywhere (chat, Favoritos tab), or a set brought, shows on it at once. */
    static void setUp(ScrollPane pane, Region content, Picks picks, Runnable refresh) {
        content.getStyleClass().add("sticker-grid");
        pane.setContent(content);
        pane.setFitToWidth(true);
        pane.getStyleClass().add("side-panel-scroll");
        PickNews.listen(picks, () -> {
            if (pane.getScene() != null) refresh.run();
        });
    }

    /** Rebuilds the grid (opening the tab, after sending, after a favourite changes): the core's tab, its sets last. */
    public void refresh() {
        tiles.next();
        content.getChildren().remove(1, content.getChildren().size()); // all but the search, which keeps the focus
        Picks.MediaTab tab = picks.stickerTab(chatId(), search.getText());
        boolean accepted = tab.accepted();
        Function<Picks.Tile, Node> tile = t -> tiles.get(t.a11y() + accepted + t.item().url(), () -> tile(t, accepted, () -> () -> { }));
        TileSections.draw(content.getChildren(), tab, s -> 6, tile,
                () -> Icons.iconButton(Icons.REPLAY, I18n.t("library.rebuildFavorites"), picks::rebuildFavorites));
        content.getChildren().addAll(sets.nodes(tab, tile, this::bringIntoView));
    }

    /** Opens {@code url}'s sticker set in this tab (from one of its stickers' menu). */
    public void showPack(String url) {
        sets.show(url);
        refresh();
    }

    private void bringIntoView(Node n) {
        applyCss();
        layout();
        double max = content.getHeight() - getViewportBounds().getHeight();
        if (max > 0) setVvalue(Math.min(1, n.getBoundsInParent().getMinY() / max));
    }

    /** Whether the open chat takes stickers, as the core says. */
    boolean accepts() {
        return picks.takes(chatId(), MediaLibrary.Kind.STICKER);
    }

    /** The open chat's id, null for none. */
    @Nullable String chatId() {
        Chat c = chat.get();
        return c == null ? null : c.id();
    }

    /** A sticker tile for the open chat as the core says it (also used by the Favoritos tab). */
    Node tile(Picks.Tile t) {
        return tile(t, accepts(), () -> () -> { });
    }

    /**
     * {@code t}'s tile for {@code accepted} (whether the open chat takes stickers), that asks {@code after} when clicked
     * what to run once its sticker went (a suggestion empties the message box, if it still holds what the sticker replaced).
     */
    Node tile(Picks.Tile t, boolean accepted, Supplier<Runnable> after) {
        MediaLibrary.Item item = t.item();
        ImageView view = new ImageView();
        Runnable send = () -> send(item, after);
        StackPane tile = MediaTile.of(view, TILE, TILE, "sticker-tile", t.a11y(), accepted, send);
        MediaLoading.track(tile, progress -> TilePreview.load(svc, view, t.picture(), t.preview(), TILE * 2, TILE * 2, progress));
        LibraryMenu.attach(tile, picks, item, this::chatId, new LibraryMenu.Doing(send, svc, this::showPack), toast);
        return tile;
    }

    /** The core sends it (or says the chat refuses it); {@code afterSent} is asked now, at the click, and run once it went. */
    private void send(MediaLibrary.Item item, Supplier<Runnable> afterSent) {
        Chat c = chat.get();
        if (c == null) return;
        Runnable after = afterSent.get(); // asked now: what the box holds at the click
        boolean accepted = accepts();
        var _ = picks.sendSticker(c.id(), item).thenRun(() -> {
            if (accepted) javafx.application.Platform.runLater(after);
        });
    }
}
