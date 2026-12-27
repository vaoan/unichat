package app.unichat.ui.timeline;

import app.unichat.api.Core;
import app.unichat.api.Writing;
import app.unichat.ui.Icons;
import app.unichat.ui.WorkingLine;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Tooltip;
import org.jspecify.annotations.Nullable;

/**
 * A composer button for the core's AI (a draft of a reply, or what's written, corrected), drawn as the core says it is
 * ({@link Writing.AiButton}), with the line under the box while it works. What it writes is the core's, and only ever
 * lands in the text box.
 */
public final class AiReplyButton {
    /** Ajustes turns it on or off for the open window. */
    public static final BooleanProperty SHOWN = new SimpleBooleanProperty(Core.ai().enabled());

    private final String icon;
    private final Button button;
    /** "Writing with …" and the seconds so far, while a draft or fix is being written. */
    private final WorkingLine status = new WorkingLine();
    private @Nullable String working;

    AiReplyButton(String styleClass, String icon, String label, Runnable pressed) {
        this.icon = icon;
        button = Icons.iconButton(icon, "", pressed);
        button.getStyleClass().add(styleClass);
        button.visibleProperty().bind(SHOWN);
        button.managedProperty().bind(SHOWN);
        show(icon, label);
    }

    Button node() { return button; }

    /** The line that says it's working; hidden otherwise. */
    Node status() { return status.node(); }

    /** Draws {@code b} as the core has it now, and {@code w}, what it's working on (null: nothing). */
    void draw(Writing.@Nullable AiButton b, Writing.@Nullable Working w) {
        if (b != null) show(b.busy() ? Icons.CLOSE : icon, b.label());
        String doing = w == null ? null : w.text();
        if (java.util.Objects.equals(doing, working)) return;
        working = doing;
        if (doing == null) status.stop();
        else status.start(doing);
    }

    private void show(String graphic, String text) {
        button.setGraphic(Icons.icon(graphic, 18));
        button.setAccessibleText(text);
        button.setTooltip(new Tooltip(text));
    }
}
