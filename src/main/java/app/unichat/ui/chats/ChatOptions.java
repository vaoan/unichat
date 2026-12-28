package app.unichat.ui.chats;

import app.unichat.api.SettingsPages;
import app.unichat.support.I18n;
import app.unichat.ui.LetGo;
import app.unichat.ui.Sheets;
import app.unichat.ui.Showing;
import app.unichat.ui.settings.PageView;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;

/**
 * A chat's own options in the window's overlay, while the core's place has them ({@link SettingsPages#CHAT}): the page
 * the core draws for the chat open, drawn as every settings page is ({@link PageView}), again whenever the core says it
 * changed. What it offers, says and refuses is the core's; closing it tells the core, and the core closes it once the
 * chat is left.
 */
public final class ChatOptions {
    private static final double WIDTH = 440;

    private final SettingsPages settings;
    private final Consumer<Node> show;
    private final Runnable hide;

    /** {@code show} puts the card over the window; {@code hide} closes it, telling the core. */
    public ChatOptions(SettingsPages settings, Consumer<Node> show, Runnable hide) {
        this.settings = settings;
        this.show = show;
        this.hide = hide;
    }

    /** Draws the options the core's place has over the window. */
    public void open() {
        VBox card = new VBox(12);
        PageView page = new PageView(PageView.Source.of(settings), () -> redraw(card));
        Button done = new Button(I18n.t("chatOptions.done"));
        done.getStyleClass().add("primary-button");
        done.setDefaultButton(true);
        done.setCancelButton(true);
        done.setOnAction(e -> hide.run());
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        card.getChildren().addAll(page, new HBox(10, grow, done));
        card.getStyleClass().addAll("card", "folder-dialog", "chat-options");
        var _ = Showing.whileShowing(card, () -> {
            settings.onChanged(() -> Platform.runLater(() -> redraw(card)));
            page.refresh();
        }, () -> LetGo.quietly("A chat's options", () -> settings.onChanged(null)));
        Sheets.focusOnShow(first(page)); // once the scroll pane's skin puts it in the scene (ui/CLAUDE.md)
        show.accept(Sheets.scrolling(card, WIDTH));
    }

    /**
     * Draws the page again, only while it shows: a press that closed the sheet (leaving the chat) would draw whatever page
     * the place has now, for nothing.
     */
    private static void redraw(VBox card) {
        if (card.getScene() != null && card.getChildren().getFirst() instanceof PageView page) page.refresh();
    }

    /** The first of the core's items, where the keyboard starts. */
    private static Node first(PageView page) {
        for (Node n : page.lookupAll("*")) {
            if (n.getProperties().containsKey(PageView.ITEM) && n.isFocusTraversable()) return n;
        }
        return page;
    }
}
