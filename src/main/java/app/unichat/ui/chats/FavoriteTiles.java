package app.unichat.ui.chats;

import app.unichat.api.ChatList;
import app.unichat.service.MediaSource;
import app.unichat.ui.Icons;
import app.unichat.ui.Nodes;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * The favorites' tiles as the core drew them ({@link ChatList.Tile}), in a {@link FavoritesRow}: built again only when
 * what they show changed (the row is drawn on every change to the list, and new tiles repaint every avatar); the
 * selection, the unread dot and what a screen reader says change on the tiles there.
 */
final class FavoriteTiles {
    private final MediaSource svc;
    private final Consumer<ChatList.Tile> open;
    private final BiFunction<String, Runnable, @Nullable ContextMenu> menu;
    /** What the tiles were built from. */
    private List<ChatList.Tile> built = List.of();

    /**
     * {@code open}: a tile chosen; {@code menu}: a row's menu by its id (the core's, a chat's or a folder's), and where
     * the focus goes back when a question it asks closes (the tile).
     */
    FavoriteTiles(MediaSource svc, Consumer<ChatList.Tile> open, BiFunction<String, Runnable, @Nullable ContextMenu> menu) {
        this.svc = svc;
        this.open = open;
        this.menu = menu;
    }

    void draw(FavoritesRow row, List<ChatList.Tile> tiles) {
        if (!sameBuild(tiles)) {
            built = tiles;
            row.setTiles(tiles.stream().map(t -> tile(t, row)).toList(), tiles.stream().map(ChatList.Tile::moreA11y).toList());
        }
        for (int i = 0; i < tiles.size(); i++) {
            ChatList.Tile t = tiles.get(i);
            Node node = row.tiles().get(i);
            Nodes.style(node, "selected", t.current());
            Node dot = node.lookup(".unread-dot");
            if (dot != null) dot.setVisible(t.unread());
            node.setAccessibleText(t.a11y());
        }
        Nodes.show(row, !tiles.isEmpty());
    }

    /** The same tiles as built: the same rows, names and pictures (the rest is changed in place). */
    private boolean sameBuild(List<ChatList.Tile> tiles) {
        if (tiles.size() != built.size()) return false;
        for (int i = 0; i < tiles.size(); i++) {
            ChatList.Tile a = tiles.get(i);
            ChatList.Tile b = built.get(i);
            if (!a.rowId().equals(b.rowId()) || !a.name().equals(b.name()) || !a.whole().equals(b.whole())
                    || !a.picture().equals(b.picture()) || !a.moreA11y().equals(b.moreA11y())) return false;
        }
        return true;
    }

    private Node tile(ChatList.Tile t, Node owner) {
        boolean folder = t.kind() == ChatList.Kind.FOLDER;
        Node picture;
        if (folder) {
            StackPane icon = new StackPane(Icons.icon(Icons.FOLDER, 22));
            icon.getStyleClass().add("favorite-folder-icon");
            icon.setMinSize(44, 44);
            icon.setMaxSize(44, 44);
            picture = icon;
        } else {
            Avatar a = new Avatar(44);
            a.show(t.picture(), svc);
            picture = a;
        }
        StackPane dot = new StackPane();
        dot.getStyleClass().add("unread-dot");
        StackPane.setAlignment(dot, Pos.TOP_RIGHT);
        StackPane av = new StackPane(picture, dot);
        av.setMaxSize(44, 44);
        VBox tile = new VBox(4, av, name(t.name(), t.whole()));
        tile.setAlignment(Pos.TOP_CENTER);
        tile.getStyleClass().add("favorite-tile");
        if (folder) tile.getStyleClass().add("favorite-folder");
        tile.setUserData(t.rowId());
        tile.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY) open.accept(t);
        });
        tile.setFocusTraversable(true);
        tile.setAccessibleRole(AccessibleRole.BUTTON);
        tile.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) open.accept(t);
        });
        tile.setOnContextMenuRequested(e -> {
            ContextMenu m = menu.apply(t.rowId(), tile::requestFocus);
            if (m != null) m.show(owner, e.getScreenX(), e.getScreenY());
        });
        return tile;
    }

    /** The name under a favorite tile: centered and cut with "…" in the tile's width (em), the whole one on hover. */
    private static Label name(String shown, String whole) {
        Label name = new Label(shown);
        name.getStyleClass().add("favorite-name");
        name.setMaxWidth(Double.MAX_VALUE);
        name.setAlignment(Pos.CENTER);
        name.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        name.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        name.setEllipsisString("…");
        name.setTooltip(new javafx.scene.control.Tooltip(whole));
        return name;
    }
}
