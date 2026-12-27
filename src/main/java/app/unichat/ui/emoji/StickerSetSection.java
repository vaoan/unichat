package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import app.unichat.model.MediaLibrary;
import app.unichat.support.I18n;
import app.unichat.ui.Icons;
import app.unichat.ui.Labels;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * The Stickers tab's sets, as the core lists and brings them ({@link Picks#sets}): one's own, then any opened from one
 * of its stickers. Each is a header that opens it, and the core is asked for it each time it opens; which are open,
 * and the one to bring into view, are this tab's.
 */
final class StickerSetSection {
    private final Picks picks;
    private final Runnable refresh;
    private final Set<String> open = new HashSet<>();
    private @Nullable String scrollTo;

    /** {@code refresh}: draws the tab again (a set opened or closed). */
    StickerSetSection(Picks picks, Runnable refresh) {
        this.picks = picks;
        this.refresh = refresh;
    }

    /**
     * The headers, and under each open one its stickers made by {@code tile} (item, what it is); the header to bring
     * into view goes to {@code show}.
     */
    List<Node> nodes(BiFunction<MediaLibrary.Item, String, Node> tile, java.util.function.Consumer<Node> show) {
        List<Picks.StickerSet> shown = picks.sets();
        List<Node> out = new ArrayList<>();
        if (shown.isEmpty()) return out;
        Label title = new Label(I18n.t("sticker.sets"));
        title.getStyleClass().add("emoji-category");
        out.add(title);
        for (Picks.StickerSet s : shown) {
            boolean isOpen = open.contains(s.url());
            Button head = new Button(s.title(), Icons.icon(isOpen ? Icons.CHEVRON_DOWN : Icons.CHEVRON_RIGHT, 14));
            head.setMnemonicParsing(false); // a set's name is its owner's: "otro_set" lost its underscore as a shortcut mark
            head.getStyleClass().add("sticker-set");
            head.setAccessibleText(I18n.t(isOpen ? "sticker.setOpenA11y" : "sticker.setClosedA11y", s.title()));
            head.setOnAction(e -> {
                if (!open.remove(s.url())) {
                    open.add(s.url());
                    picks.openSet(s.url()); // asked again each time it opens: the core answers what it keeps at once
                }
                refresh.run();
            });
            out.add(head);
            if (isOpen) out.add(body(s, tile));
            if (s.url().equals(scrollTo)) {
                show.accept(head);
                if (s.loaded() || s.failed()) scrollTo = null;
            }
        }
        return out;
    }

    /** Opens {@code url}'s set and brings it into view (the core lists it if it isn't one of yours). */
    void show(String url) {
        open.add(url);
        scrollTo = url;
        picks.openSet(url);
    }

    private Node body(Picks.StickerSet s, BiFunction<MediaLibrary.Item, String, Node> tile) {
        if (!s.loaded()) {
            if (s.failed()) return Labels.help(I18n.t("sticker.setFailed"));
            if (!s.loading()) picks.openSet(s.url());
            return Labels.help(I18n.t("sticker.setLoading"));
        }
        FlowPane grid = new FlowPane(6, 6);
        for (Picks.Sticker st : s.stickers()) grid.getChildren().add(tile.apply(st.item(), st.what()));
        return grid;
    }
}
