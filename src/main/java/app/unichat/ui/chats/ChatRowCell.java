package app.unichat.ui.chats;

import app.unichat.api.ChatList;
import app.unichat.service.MediaSource;
import app.unichat.ui.Icons;
import app.unichat.ui.ListRows;
import app.unichat.ui.Nodes;
import app.unichat.ui.Theme;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/** A row of the chat lists as the core drew it ({@link ChatList.Row}): a chat, a server, one to add or to join, a folder. */
final class ChatRowCell extends ListCell<ChatList.Row> implements ListRows.Redrawable {
    private static final double TILE = 44;
    private final MediaSource svc;
    private final Avatar avatar = new Avatar(44);
    /** A folder's tile, where a chat has its picture. */
    private final StackPane folderTile = new StackPane(Icons.icon(Icons.FOLDER, 22));
    private final Label name = new Label();
    private final Label stamp = new Label();
    private final Label accountTag = new Label();
    private final Label preview = new Label();
    private final Label badge = new Label();
    private final HBox flags = new HBox(4);
    private final Label disclosure = new Label();
    private static final Insets COMPACT = new Insets(4, 10, 4, 10);
    private static final Insets NORMAL = new Insets(8, 10, 8, 10);
    /** Built once per row and only shown or hidden: rows are drawn again on every change, and new icons repaint them. */
    private final Node reminderFlag = Icons.icon(Icons.CLOCK, 13);
    private final Node mutedFlag = Icons.icon(Icons.BELL_OFF, 13);
    private final Node pinnedFlag = Icons.icon(Icons.PIN, 13);
    /** The account tag shown now: drawn again only when it changes, and always the first time (or an empty one shows). */
    private ChatList.@Nullable AccountTag shownAccount;
    private boolean accountDrawn;
    private final HBox root;

    /** {@code open}: a row clicked; {@code menu}: a row's menu (null for none), shown over {@code owner}. */
    ChatRowCell(MediaSource svc, Consumer<ChatList.Row> open, Function<ChatList.Row, @Nullable ContextMenu> menu, Node owner) {
        this.svc = svc;
        getStyleClass().add("chat-cell");
        name.getStyleClass().add("chat-name");
        stamp.getStyleClass().add("chat-stamp");
        stamp.setMinWidth(USE_PREF_SIZE);
        preview.getStyleClass().add("chat-preview");
        badge.getStyleClass().add("unread-badge");
        badge.setMinWidth(USE_PREF_SIZE);
        flags.setMinWidth(USE_PREF_SIZE);
        flags.setAlignment(Pos.CENTER_RIGHT);
        flags.getStyleClass().add("chat-flags");
        flags.getChildren().addAll(reminderFlag, mutedFlag, pinnedFlag);
        folderTile.getStyleClass().add("folder-tile");
        folderTile.setMinSize(TILE, TILE);
        folderTile.setPrefSize(TILE, TILE);
        folderTile.setMaxSize(TILE, TILE);
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        name.setMinWidth(0);
        accountTag.getStyleClass().add("account-tag");
        accountTag.setMinWidth(USE_PREF_SIZE);
        HBox top = new HBox(6, name, grow, accountTag, stamp);
        top.setAlignment(Pos.CENTER_LEFT);
        Region grow2 = new Region();
        HBox.setHgrow(grow2, Priority.ALWAYS);
        preview.setMinWidth(0);
        HBox bottom = new HBox(6, preview, grow2, flags, badge);
        bottom.setAlignment(Pos.CENTER_LEFT);
        VBox text = new VBox(2, top, bottom);
        text.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(text, Priority.ALWAYS);
        text.setMinWidth(0);
        disclosure.getStyleClass().add("disclosure");
        disclosure.setMinWidth(USE_PREF_SIZE);
        root = new HBox(12, new StackPane(avatar, folderTile), text, disclosure);
        root.setAlignment(Pos.CENTER_LEFT);
        root.setMinWidth(0);
        // Size cells to the viewport instead of their content, so no horizontal scrollbar appears.
        setPrefWidth(0);
        setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && getItem() != null) open.accept(getItem());
        });
        setOnContextMenuRequested(e -> {
            // Anchored to the column: rows are redrawn as messages arrive, and a menu closes with its owner.
            ContextMenu m = getItem() == null ? null : menu.apply(getItem());
            if (m != null) m.show(owner, e.getScreenX(), e.getScreenY());
            e.consume();
        });
    }

    /** Draws its row again, keeping it. */
    @Override public void redraw() {
        if (getItem() != null && !isEmpty()) updateItem(getItem(), false);
    }

    @Override
    protected void updateItem(ChatList.Row r, boolean isEmpty) {
        super.updateItem(r, isEmpty);
        app.unichat.support.Drawing.run(() -> drawItem(r, isEmpty));
    }

    /** {@code r} drawn from what the core sent with it: nothing here waits on the core. */
    private void drawItem(ChatList.@Nullable Row r, boolean isEmpty) {
        if (isEmpty || r == null) {
            setGraphic(null);
            setAccessibleText(null);
            pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("current"), false);
            return;
        }
        boolean compact = Theme.compactList(); // the core's look, as the window holds it: drawing never asks
        pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("compact"), compact);
        draw(r);
        setGraphic(root);
        setAccessibleText(r.a11y());
        Insets padding = compact ? COMPACT : NORMAL;
        if (!padding.equals(getPadding())) setPadding(padding);
        pseudoClassStateChanged(javafx.css.PseudoClass.getPseudoClass("current"), r.current());
    }

    private void draw(ChatList.Row r) {
        boolean folder = r.kind() == ChatList.Kind.FOLDER;
        Nodes.show(folderTile, folder);
        Nodes.show(avatar, !folder);
        if (folder) folderTile.setStyle("-fx-background-color: " + r.picture().color() + ";");
        else avatar.show(r.picture(), svc);
        name.setText(r.title());
        Nodes.style(name, "unjoined", r.kind() == ChatList.Kind.UNJOINED);
        if (r.kind() == ChatList.Kind.SERVER && disclosure.getGraphic() == null) disclosure.setGraphic(Icons.icon(Icons.CHEVRON_RIGHT, 14));
        Nodes.show(disclosure, r.kind() == ChatList.Kind.SERVER);
        drawAccount(r.account());
        stamp.setText(r.stamp());
        Nodes.style(name, "unread", r.unread());
        Nodes.style(stamp, "unread", r.unread() && !r.marks().muted());
        Nodes.style(preview, "typing", r.typing());
        TypingDots.show(preview, r.typing() ? r.preview() : null); // cells are recycled: this one may have been someone typing
        if (!r.typing()) preview.setText(r.preview());
        Nodes.style(preview, "unread", r.unread());
        Nodes.show(reminderFlag, r.marks().reminder());
        Nodes.show(mutedFlag, r.marks().muted());
        Nodes.show(pinnedFlag, r.marks().pinned());
        ChatList.Badge b = r.badge();
        badge.setText(b == null ? "" : b.text());
        Nodes.show(badge, b != null);
        Nodes.style(badge, "muted", b != null && b.muted());
        Nodes.style(badge, "dot", b != null && b.dot());
    }

    /** Several accounts on this network: a tiny avatar says which one (its whole name on hover and for a screen reader). */
    private void drawAccount(ChatList.@Nullable AccountTag tag) {
        if (accountDrawn && Objects.equals(tag, shownAccount)) return;
        accountDrawn = true;
        shownAccount = tag;
        accountTag.setText(tag == null ? "" : tag.shortName());
        accountTag.setStyle(tag == null ? "" : "-fx-background-color: " + tag.color() + ";");
        accountTag.setTooltip(tag == null ? null : new javafx.scene.control.Tooltip(tag.name()));
        Nodes.show(accountTag, tag != null);
    }
}
