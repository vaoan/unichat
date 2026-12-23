package app.unichat.ui;

import app.unichat.api.Bars;

import app.unichat.ui.chats.AccountAlertBar;
import javafx.geometry.Pos;
import javafx.scene.AccessibleAttribute;
import javafx.scene.AccessibleRole;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * "Unichat 1.2 is available", at the foot of the chat list like {@link AccountAlertBar}: never over the chats, never
 * a window. It draws the core's line ({@link Bars#update}): "Descargar" opens its page, the cross dismisses it.
 */
final class UpdateBar extends VBox {
    private final Runnable dismiss;
    private final Consumer<String> openLink;
    private Bars.@Nullable UpdateLine shown;

    UpdateBar(Runnable dismiss, Consumer<String> openLink) {
        this.dismiss = dismiss;
        this.openLink = openLink;
        getStyleClass().add("account-alerts");
        setAccessibleRole(AccessibleRole.TEXT);
        setMinHeight(USE_PREF_SIZE);
        Nodes.show(this, false);
    }

    /** Shows {@code u}, or nothing with null. */
    void show(Bars.@Nullable UpdateLine u) {
        if (Objects.equals(u, shown)) return;
        shown = u;
        getChildren().clear();
        Nodes.show(this, u != null);
        if (u == null) {
            setAccessibleText(null);
            return;
        }
        Label line = new Label(u.text());
        line.setWrapText(true);
        line.setMinWidth(0);
        line.setMinHeight(USE_PREF_SIZE);
        line.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(line, Priority.ALWAYS);
        Button download = new Button(u.download());
        download.getStyleClass().add("alert-action");
        download.setMinWidth(USE_PREF_SIZE);
        download.setAccessibleText(u.downloadA11y());
        download.setOnAction(e -> openLink.accept(u.address()));
        Button later = Icons.iconButton(Icons.CLOSE, u.dismiss(), dismiss);
        later.setMinWidth(USE_PREF_SIZE);
        HBox row = new HBox(8, Icons.icon(Icons.DOWNLOAD, 16), line, download, later);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("account-alert", "update");
        getChildren().add(row);
        setAccessibleText(u.text());
        notifyAccessibleAttributeChanged(AccessibleAttribute.TEXT);
    }
}
