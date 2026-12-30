package app.unichat.ui.chats;

import app.unichat.api.Bars;
import app.unichat.ui.Icons;
import app.unichat.ui.NetworkIcons;
import app.unichat.model.Network;
import javafx.geometry.Pos;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * The accounts that aren't working, at the foot of the chat list so the chats above don't jump when a bridge flickers.
 * It draws the core's lines ({@link Bars#alerts}): one that needs the person gets its button, one that fixes itself none,
 * and one the person may dismiss its cross.
 */
public final class AccountAlertBar extends VBox {
    private final Consumer<Network> fix;
    private final Consumer<Network> dismiss;
    private List<Bars.AccountAlert> shown = List.of();

    /** {@code fix}: the person pressed an alert's button; {@code dismiss}: its cross, where the core gives one. */
    public AccountAlertBar(Consumer<Network> fix, Consumer<Network> dismiss) {
        this.fix = fix;
        this.dismiss = dismiss;
        getStyleClass().add("account-alerts");
        setAccessibleRole(AccessibleRole.TEXT);
        setMinHeight(USE_PREF_SIZE);
        setVisible(false);
        setManaged(false);
    }

    /** Rebuilds the bar; screen readers hear it when it changes. */
    public void show(List<Bars.AccountAlert> alerts) {
        if (alerts.equals(shown)) return;
        shown = alerts;
        getChildren().clear();
        alerts.forEach(a -> getChildren().add(row(a)));
        setVisible(!alerts.isEmpty());
        setManaged(!alerts.isEmpty());
        String spoken = alerts.stream().map(Bars.AccountAlert::detail).collect(Collectors.joining(" "));
        setAccessibleText(spoken.isEmpty() ? null : spoken);
        if (!spoken.isEmpty()) notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
    }

    private HBox row(Bars.AccountAlert a) {
        Label text = new Label(a.line());
        text.setWrapText(true);
        text.setMinWidth(0);
        text.setMinHeight(USE_PREF_SIZE);
        text.setMaxWidth(Double.MAX_VALUE);
        text.setTooltip(new Tooltip(a.detail()));
        HBox.setHgrow(text, Priority.ALWAYS);
        if (a.fix().isEmpty()) return row("recovering", NetworkIcons.tile(a.network(), 14, "alert-network"), text);
        Button button = new Button(a.fix());
        button.getStyleClass().add("alert-action");
        button.setMinWidth(USE_PREF_SIZE);
        button.setAccessibleText(a.fixA11y());
        button.setOnAction(e -> fix.accept(a.network()));
        if (a.dismiss().isEmpty()) return row("relink", NetworkIcons.tile(a.network(), 16, "alert-network"), text, button);
        Button cross = Icons.iconButton(Icons.CLOSE, a.dismiss(), () -> dismiss.accept(a.network()));
        cross.setMinWidth(USE_PREF_SIZE);
        return row("relink", NetworkIcons.tile(a.network(), 16, "alert-network"), text, button, cross);
    }

    private static HBox row(String kind, javafx.scene.Node... nodes) {
        HBox row = new HBox(8, nodes);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("account-alert", kind);
        return row;
    }
}
