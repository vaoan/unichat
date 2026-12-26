package app.unichat.ui.chats;

import app.unichat.api.LoadOlderChats;
import app.unichat.api.LoadOlderChats.OlderChatsPlan;
import app.unichat.api.LoadOlderChats.OlderChatsView;
import app.unichat.model.Network;
import app.unichat.ui.KeptPlace;
import app.unichat.ui.NetworkIcons;
import app.unichat.ui.Sheets;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The warning before every "Load older chats", in the window's overlay, as the core words it ({@link LoadOlderChats}):
 * per network, what its step asks for, whether its bridge restarts, and the risks. Cancel is first and focused, so
 * neither a stray click nor Enter loads. A risky network (Instagram) runs only when its box is ticked on this click: it's
 * off each time, and the core says again on each tick whether Load would run anything. Load tells the core, which runs
 * what runs and closes the sheet.
 */
public final class OlderChatsSheet {
    private static final double WIDTH = 440;

    private final Consumer<Node> show;
    private final Runnable hide;
    private final LoadOlderChats older;
    private final KeptPlace place;

    /** {@code show} and {@code hide}: the window's overlay, as {@code DeleteSheet} takes them; {@code older}: the core's. */
    public OlderChatsSheet(Consumer<Node> show, Runnable hide, LoadOlderChats older, KeptPlace place) {
        this.show = show;
        this.hide = hide;
        this.older = older;
        this.place = place;
    }

    /** Shows the sheet the window's place has, as the core words it; one with nothing to ask is closed. */
    public void open() {
        OlderChatsView v = older.view(List.of());
        if (v.plans().isEmpty()) {
            hide.run();
            return;
        }
        VBox card = new VBox();
        card.getStyleClass().addAll("card", "folder-dialog", "older-chats-sheet");
        Label title = wrapping(v.title());
        title.getStyleClass().add("sheet-title");
        List<CheckBox> ticks = new ArrayList<>();
        List<Node> rows = new ArrayList<>();
        for (OlderChatsPlan p : v.plans()) rows.add(row(p, ticks));
        Label traffic = wrapping(v.traffic());
        Button go = new Button(v.load());
        go.getStyleClass().add("primary-button");
        go.setDisable(!v.loadable());
        ticks.forEach(t -> t.selectedProperty().addListener((o, was, on) -> go.setDisable(!older.view(ticked(ticks)).loadable())));
        go.setOnAction(e -> {
            List<Network> ticked = ticked(ticks);
            go.setDisable(true); // once: the core closes the sheet as it runs
            place.call(() -> { var _ = older.load(ticked); });
        });
        Button cancel = new Button(v.cancel());
        cancel.getStyleClass().add("secondary-button");
        cancel.setCancelButton(true);
        cancel.setAccessibleHelp(title.getText() + " " + traffic.getText()); // the focus starts here: a screen reader says what's asked
        cancel.setOnAction(e -> hide.run());
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        card.getChildren().add(title);
        card.getChildren().addAll(rows);
        card.getChildren().addAll(traffic, new HBox(10, grow, cancel, go));
        // Enter answers the button that has the focus (Cancel at first), as Space does, on every system.
        card.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ENTER && card.getScene() != null && card.getScene().getFocusOwner() instanceof Button b) {
                b.fire();
                e.consume();
            }
        });
        show.accept(Sheets.scrolling(card, WIDTH));
        Sheets.focusOnShow(cancel);
    }

    /** The risky networks ticked now. */
    private static List<Network> ticked(List<CheckBox> ticks) {
        return ticks.stream().filter(CheckBox::isSelected).map(t -> (Network) t.getUserData()).toList();
    }

    /** A network's row: its icon and name, what it asks for, and what happens; focusable with all it says. */
    private static Node row(OlderChatsPlan p, List<CheckBox> ticks) {
        Network n = p.network();
        Label name = new Label(p.name());
        name.getStyleClass().add("older-chats-network");
        VBox texts = new VBox(2, name);
        for (String line : p.lines()) texts.getChildren().add(wrapping(line));
        HBox.setHgrow(texts, Priority.ALWAYS);
        texts.setMinWidth(0);
        Node icon = NetworkIcons.tile(n, 28, "older-chats-icon"); // white on the network's colour, as on the rail
        HBox row = new HBox(10, icon, texts);
        row.setAlignment(Pos.TOP_LEFT);
        row.getStyleClass().add("older-chats-row");
        row.setFocusTraversable(true);
        row.setAccessibleRole(AccessibleRole.TEXT);
        row.setAccessibleText(p.a11y());
        String tickText = p.tick();
        if (tickText == null) return row;
        CheckBox tick = new CheckBox(tickText);
        tick.setUserData(n);
        tick.setWrapText(true);
        tick.setMinHeight(Region.USE_PREF_SIZE);
        ticks.add(tick);
        VBox out = new VBox(6, row, tick);
        String riskText = p.risk();
        if (riskText != null) {
            Label risk = wrapping(riskText);
            risk.getStyleClass().addAll("settings-help", "risk-notice", "older-chats-risk");
            risk.setMaxWidth(Double.MAX_VALUE);
            out.getChildren().add(risk);
        }
        return out;
    }

    private static Label wrapping(String text) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.setMinHeight(Region.USE_PREF_SIZE);
        return l;
    }
}
