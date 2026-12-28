package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import app.unichat.model.Chat;
import app.unichat.model.MediaLibrary;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Icons;
import app.unichat.ui.Labels;
import app.unichat.ui.SearchFields;
import app.unichat.ui.media.MediaLoading;
import app.unichat.ui.media.MediaTile;
import app.unichat.ui.media.MessageMedia;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.List;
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

    /** Rebuilds the grid (opening the tab, after sending, after a favourite changes). */
    public void refresh() {
        tiles.next();
        content.getChildren().remove(1, content.getChildren().size()); // all but the search, which keeps the focus
        boolean accepted = accepts();
        if (!accepted) content.getChildren().add(Labels.help(I18n.t("sticker.networkRefuses")));
        if (!search.getText().isBlank()) {
            found(search.getText(), accepted);
            return;
        }
        String favorite = I18n.t("library.stickerFavorite");
        String recent = I18n.t("library.stickerRecent");
        List<MediaLibrary.Item> favorites = picks.favorites(MediaLibrary.Kind.STICKER);
        List<MediaLibrary.Item> recents = picks.recents(MediaLibrary.Kind.STICKER);
        section(I18n.t("library.favorites"), favorites, i -> favorite, accepted,
                Icons.iconButton(Icons.REPLAY, I18n.t("library.rebuildFavorites"), picks::rebuildFavorites));
        section(I18n.t("library.recents"), recents, i -> recent, accepted, null);
        List<Node> setNodes = sets.nodes((item, what) -> tiles.get(what + accepted + item.url(), () -> tile(item, what, accepted)),
                this::bringIntoView);
        if (favorites.isEmpty() && recents.isEmpty() && setNodes.isEmpty()) content.getChildren().add(Labels.help(I18n.t("sticker.none")));
        content.getChildren().addAll(setNodes);
    }

    /** What {@code query} finds, as the core searched it: the stickers of the emoji it names or holds, and the sets named. */
    private void found(String query, boolean accepted) {
        Picks.Found found = picks.findStickers(query);
        if (!found.notice().isEmpty()) content.getChildren().add(Labels.help(found.notice()));
        stickers(I18n.t("sticker.searchFound"), found.stickers(), accepted);
        for (Picks.StickerSet p : found.sets()) stickers(p.title(), p.stickers(), accepted);
    }

    /** A section of stickers the core said what each is. */
    private void stickers(String title, List<Picks.Sticker> said, boolean accepted) {
        java.util.Map<String, String> what = new java.util.HashMap<>();
        for (Picks.Sticker st : said) what.put(st.item().url(), st.what());
        section(title, said.stream().map(Picks.Sticker::item).toList(), i -> what.getOrDefault(i.url(), ""), accepted, null);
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

    private void section(String title, List<MediaLibrary.Item> items, Function<MediaLibrary.Item, String> what, boolean accepted, @Nullable Node action) {
        if (items.isEmpty()) return;
        Label t = new Label(title);
        t.setMnemonicParsing(false); // a set's name is its owner's
        t.getStyleClass().add("emoji-category");
        Node header = t;
        if (action != null) {
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            HBox row = new HBox(4, t, gap, action);
            row.setAlignment(Pos.CENTER_LEFT);
            header = row;
        }
        FlowPane grid = new FlowPane(6, 6);
        for (MediaLibrary.Item i : items) {
            String w = what.apply(i);
            grid.getChildren().add(tiles.get(w + accepted + i.url(), () -> tile(i, w, accepted)));
        }
        content.getChildren().addAll(header, grid);
    }

    /** Whether the open chat takes stickers, as the core says. */
    boolean accepts() {
        return picks.takes(chatId(), MediaLibrary.Kind.STICKER);
    }

    /** The open chat's id, null for none. */
    private @Nullable String chatId() {
        Chat c = chat.get();
        return c == null ? null : c.id();
    }

    /** A sticker tile for the open chat (also used by the Favoritos tab). */
    Node tile(MediaLibrary.Item item, String what) {
        return tile(item, what, accepts());
    }

    /**
     * A tile for {@code accepted} (whether the open chat takes stickers), that asks {@code after} when clicked what to
     * run once its sticker went (a suggestion empties the message box, if it still holds what the sticker replaced).
     */
    Node tile(MediaLibrary.Item item, String what, boolean accepted, Supplier<Runnable> after) {
        ImageView view = new ImageView();
        Runnable send = () -> send(item, after);
        StackPane tile = MediaTile.of(view, TILE, TILE, "sticker-tile",
                I18n.t(accepted ? "library.tileSend" : "library.stickerTileRefused", what), accepted, send);
        MediaLoading.track(tile, progress -> MessageMedia.loadMedia(svc, view, MediaItems.message(item), TILE * 2, TILE * 2, progress));
        LibraryMenu.attach(tile, picks, item, this::chatId, new LibraryMenu.Doing(send, svc, this::showPack), toast);
        return tile;
    }

    private Node tile(MediaLibrary.Item item, String what, boolean accepted) {
        return tile(item, what, accepted, () -> () -> { });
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
