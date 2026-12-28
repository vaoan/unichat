package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import app.unichat.ui.Labels;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.ToDoubleFunction;

/** Draws a media tab as the core lays it out ({@link Picks.MediaTab}): its notices, then each section's title, notice and tiles. */
final class TileSections {
    private TileSections() {}

    /**
     * {@code tab}'s nodes, each section's tiles {@code gap} apart and made by {@code tile}; a section that offers it gets
     * {@code rebuild} beside its title (null: this tab offers none).
     */
    static void draw(List<Node> into, Picks.MediaTab tab, ToDoubleFunction<Picks.TileSection> gap, Function<Picks.Tile, Node> tile,
                     @Nullable Supplier<Node> rebuild) {
        for (String n : tab.notices()) into.add(Labels.help(n));
        for (Picks.TileSection s : tab.sections()) {
            if (!s.title().isEmpty()) into.add(header(s, rebuild));
            if (!s.notice().isEmpty()) into.add(Labels.help(s.notice()));
            if (s.tiles().isEmpty()) continue;
            double apart = gap.applyAsDouble(s);
            FlowPane grid = new FlowPane(apart, apart);
            for (Picks.Tile t : s.tiles()) grid.getChildren().add(tile.apply(t));
            into.add(grid);
        }
    }

    private static Node header(Picks.TileSection s, @Nullable Supplier<Node> rebuild) {
        Label t = new Label(s.title());
        t.setMnemonicParsing(false); // a set's name is its owner's
        t.getStyleClass().add("emoji-category");
        if (!s.rebuild() || rebuild == null) return t;
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox row = new HBox(4, t, gap, rebuild.get());
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }
}
