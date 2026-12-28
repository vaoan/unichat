package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import app.unichat.ui.FxCoalescer;
import app.unichat.ui.Nodes;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Above the message box, when what's typed is one emoji alone: the stickers of that emoji (favourites, recents, then the
 * sets), as Telegram suggests them; one click sends it in place of the emoji, which leaves the box. Hidden otherwise,
 * and when turned off (Ajustes → Apariencia → Escritura).
 */
public final class StickerSuggestions {
    private final StickerGrid grid;
    private final Picks picks;
    private final ObservableValue<String> typed;
    private final Supplier<@Nullable String> chat;
    private final Supplier<Runnable> clearer;
    private final HBox row = new HBox(6);
    private final ScrollPane node = new ScrollPane(row);
    private final FxCoalescer redraw = new FxCoalescer(this::redraw);
    /** What's shown (whether the chat takes stickers, and which): the same again doesn't rebuild the tiles. */
    private List<String> shown = List.of();

    /**
     * {@code clearer}: asked at a click, what empties the box once the sticker went (if it still holds the emoji). The
     * window calls {@link #refresh} when the chat, the box's mode or the settings change; what to offer is the core's
     * ({@link Picks#suggestions}).
     */
    public StickerSuggestions(StickerGrid grid, Picks picks, ObservableValue<String> typed, Supplier<@Nullable String> chat,
                              Supplier<Runnable> clearer) {
        this.grid = grid;
        this.picks = picks;
        this.typed = typed;
        this.chat = chat;
        this.clearer = clearer;
        node.setFitToHeight(true);
        node.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        node.getStyleClass().addAll("sticker-suggestions", "side-panel-scroll");
        typed.addListener((o, a, t) -> redraw.request());
        PickNews.listen(picks, redraw::request); // a set brought later adds its stickers, whether the tab shows or not
        Nodes.show(node, false);
    }

    public Node node() {
        return node;
    }

    /** Draws it again for what's true now (another chat, an edit begun or ended, the setting changed). */
    public void refresh() {
        redraw.request();
    }

    private void redraw() {
        String open = chat.get();
        Picks.Suggested s = open == null ? Picks.Suggested.NONE : picks.suggestions(open, typed.getValue() == null ? "" : typed.getValue());
        boolean accepted = grid.accepts();
        List<String> now = new ArrayList<>();
        if (!s.stickers().isEmpty()) now.add(String.valueOf(accepted));
        for (Picks.Sticker st : s.stickers()) now.add(st.item().url());
        if (now.equals(shown)) return;
        shown = now;
        row.getChildren().clear();
        for (Picks.Sticker st : s.stickers()) row.getChildren().add(grid.tile(st.item(), picks.tileText(open, app.unichat.model.MediaLibrary.Kind.STICKER, st.what()), accepted, clearer));
        node.setAccessibleText(s.stickers().isEmpty() ? null : s.a11y());
        Nodes.show(node, !s.stickers().isEmpty());
    }
}
