package app.unichat.ui.timeline;

import app.unichat.api.Timeline;
import app.unichat.ui.Nodes;
import app.unichat.ui.Showing;
import app.unichat.ui.Theme;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.HBox;

/**
 * "Cargar mensajes anteriores", a thin bar right above the message list while the chat has older history to load (as
 * reaching the list's top does): a wheel and "Cargando…" while it loads, gone at the chat's start, as the core says
 * ({@link Timeline#older}). It stays a button
 * while loading, so the keyboard's focus never falls off it; a press then does nothing more.
 */
final class OlderBar {
    private final HBox box;
    private final Button load = new Button();
    private final ProgressIndicator wheel = new ProgressIndicator();

    OlderBar(Runnable onLoad) {
        load.getStyleClass().add("older-load");
        load.setMnemonicParsing(false);
        load.setOnAction(e -> onLoad.run());
        wheel.getStyleClass().add("older-wheel");
        Showing.spinWhileSeen(wheel);
        load.setGraphic(wheel);
        box = new HBox(load);
        box.setAlignment(Pos.CENTER);
        box.getStyleClass().add("older-bar");
        show(new Timeline.OlderView(false, false, ""));
    }

    Node node() { return box; }

    Button button() { return load; }

    /** As the core says: shown while there's older history or it's loading, with its words. */
    void show(Timeline.OlderView v) {
        load.setText(v.label());
        load.setAccessibleText(v.label());
        Nodes.style(load, "loading", v.loading());
        Nodes.show(wheel, v.loading() && !Theme.reduceMotion());
        Nodes.show(box, v.shown());
    }

    boolean shown() { return box.isVisible(); }

    /** Whether it says it's loading. */
    boolean loading() { return load.getStyleClass().contains("loading"); }
}
