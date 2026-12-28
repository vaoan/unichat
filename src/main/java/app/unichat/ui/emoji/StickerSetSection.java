package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import app.unichat.ui.Icons;
import app.unichat.ui.Labels;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The Stickers tab's sets as the core draws them for this window ({@link Picks.MediaTab#sets}): each a header that opens
 * or closes it ({@link Picks#openSet}/{@link Picks#closeSet}), and under an open one what the core says (being brought,
 * couldn't be) or its tiles. Only the one to bring into view is this tab's.
 */
final class StickerSetSection {
    private final Picks picks;
    private final Runnable refresh;
    private @Nullable String scrollTo;

    /** {@code refresh}: draws the tab again (a set opened or closed). */
    StickerSetSection(Picks picks, Runnable refresh) {
        this.picks = picks;
        this.refresh = refresh;
    }

    /** {@code tab}'s sets, each sticker made by {@code tile}; the header to bring into view goes to {@code show}. */
    List<Node> nodes(Picks.MediaTab tab, Function<Picks.Tile, Node> tile, Consumer<Node> show) {
        List<Node> out = new ArrayList<>();
        if (tab.sets().isEmpty()) return out;
        Label title = new Label(tab.setsTitle());
        title.getStyleClass().add("emoji-category");
        out.add(title);
        for (Picks.SetSection s : tab.sets()) {
            Button head = new Button(s.title(), Icons.icon(s.open() ? Icons.CHEVRON_DOWN : Icons.CHEVRON_RIGHT, 14));
            head.setMnemonicParsing(false); // a set's name is its owner's: "otro_set" lost its underscore as a shortcut mark
            head.getStyleClass().add("sticker-set");
            head.setAccessibleText(s.a11y());
            head.setOnAction(e -> {
                if (s.open()) picks.closeSet(s.url());
                else picks.openSet(s.url());
                refresh.run();
            });
            out.add(head);
            if (s.open()) out.add(body(s, tile));
            if (s.url().equals(scrollTo)) {
                show.accept(head);
                if (!s.loading()) scrollTo = null;
            }
        }
        return out;
    }

    /** Opens {@code url}'s set and brings it into view (the core lists it if it isn't one of yours). */
    void show(String url) {
        scrollTo = url;
        picks.openSet(url);
    }

    private static Node body(Picks.SetSection s, Function<Picks.Tile, Node> tile) {
        if (!s.notice().isEmpty()) return Labels.help(s.notice());
        FlowPane grid = new FlowPane(6, 6);
        for (Picks.Tile t : s.tiles()) grid.getChildren().add(tile.apply(t));
        return grid;
    }
}
