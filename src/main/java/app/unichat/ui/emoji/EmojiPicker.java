package app.unichat.ui.emoji;

import app.unichat.ui.Nodes;
import app.unichat.api.Picks;
import app.unichat.model.MediaLibrary;

import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.layout.VBox;
import javafx.stage.Popup;

import java.util.List;
import java.util.function.Consumer;

/** The emoji list, one emoji's button, and the reaction picker (a popup with the list); also the quick-reaction set. */
public final class EmojiPicker {
    private EmojiPicker() {}

    /** The usual quick reactions (the core's). */
    public static final List<String> QUICK = app.unichat.service.picks.EmojiList.QUICK;

    /** One emoji, its accessible text the core's, with its menu; using it makes it a recent. */
    static Button button(String e, Consumer<String> onPick, Picks library, Consumer<String> toast) {
        Button b = new Button(e);
        b.getStyleClass().add("emoji-button");
        b.setAccessibleText(library.emoji(e).a11y());
        if (EmojiArt.inPieces(e)) drawn(b, e);
        Runnable use = () -> {
            onPick.accept(e);
            library.used(MediaLibrary.emoji(e));
        };
        b.setOnAction(ev -> use.run());
        LibraryMenu.attach(b, library, MediaLibrary.emoji(e), () -> null, use, toast);
        return b;
    }

    /** Hidden until its picture is ready; for good if there's none (better missing than in pieces). */
    private static void drawn(Button b, String e) {
        Nodes.show(b, false);
        EmojiArt.whenDrawn(e, img -> {
            if (img == null) return;
            javafx.scene.image.ImageView view = new javafx.scene.image.ImageView(img);
            view.setPreserveRatio(true);
            view.setSmooth(true);
            view.fitHeightProperty().bind(b.fontProperty().map(f -> f.getSize() * EmojiArt.FIT));
            b.setText(null);
            b.setGraphic(view);
            Nodes.show(b, true);
        });
    }

    /** Shows the picker anchored above {@code anchor}; {@code onPick} receives the emoji. */
    public static void show(Node anchor, Picks picks, Consumer<String> onPick) {
        showAbove(picker(anchor, picks, Picks.EmojiMode.PLAIN, onPick), anchor);
    }

    /**
     * The picker to react with, not shown yet ({@link #showAbove}): the ones reacted with most first, and the search box
     * ready to type in once it shows.
     */
    public static Popup forReaction(Node anchor, Picks library, Consumer<String> onPick) {
        return picker(anchor, library, Picks.EmojiMode.REACTIONS, onPick);
    }

    /** Shows {@code popup} (a picker) above {@code anchor}. */
    public static void showAbove(Popup popup, Node anchor) {
        var b = anchor.localToScreen(anchor.getBoundsInLocal());
        popup.show(anchor, b.getMinX(), b.getMinY() - 390);
    }

    private static Popup picker(Node anchor, Picks library, Picks.EmojiMode mode, Consumer<String> onPick) {
        Popup popup = new Popup();
        popup.setAutoHide(true);
        EmojiGrid grid = new EmojiGrid(library, mode, e -> {
            onPick.accept(e);
            popup.hide();
        }, t -> { });
        grid.setPrefSize(340, 380);
        grid.getStylesheets().addAll(anchor.getScene().getStylesheets());
        VBox wrap = new VBox(grid);
        wrap.getStyleClass().add("popup-surface");
        wrap.getStyleClass().addAll(anchor.getScene().getRoot().getStyleClass());
        wrap.setStyle(anchor.getScene().getRoot().getStyle());
        popup.getContent().add(wrap);
        popup.addEventHandler(javafx.stage.WindowEvent.WINDOW_SHOWN, e -> grid.searchField().requestFocus());
        return popup;
    }
}
