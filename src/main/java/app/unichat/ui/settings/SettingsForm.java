package app.unichat.ui.settings;

import app.unichat.ui.Labels;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

/** What the settings pages are made of: a page, its groups and rows (each control is the core's item, {@link ItemControls}). */
final class SettingsForm {
    private SettingsForm() {}

    static VBox page(String title, Node... nodes) {
        VBox v = new VBox(16);
        v.getStyleClass().add("settings-page");
        if (!title.isEmpty()) { // a sign-in's group has its screen's title already
            Label t = new Label(title);
            t.getStyleClass().add("settings-title");
            v.getChildren().add(t);
        }
        v.getChildren().addAll(nodes);
        return v;
    }

    static VBox group(String title, Node... rows) {
        Label t = new Label(title);
        t.getStyleClass().add("settings-group-title");
        VBox box = new VBox(0, rows);
        box.getStyleClass().add("settings-group");
        return new VBox(6, t, box);
    }

    static Node row(String label, @Nullable String help, Node control) {
        Label l = new Label(label);
        l.getStyleClass().add("settings-label");
        l.setWrapText(true); // beside a wide control (chips) a long name goes on two lines, never "Borrar fotos y video…"
        l.setMinHeight(Region.USE_PREF_SIZE);
        VBox text = new VBox(2, l);
        if (help != null) {
            Label h = Labels.help(help);
            text.getChildren().add(h);
        }
        if (control.getAccessibleText() == null) control.setAccessibleText(label);
        if (help != null && control.getAccessibleHelp() == null) control.setAccessibleHelp(help);
        return new SettingsRow(text, control); // beside the text, or under it when it would squeeze it
    }

    /** A row with its control under the text, for one too wide to sit beside it (beside, the label was squeezed). */
    static Node stacked(String label, @Nullable String help, Node control) {
        Label l = new Label(label);
        l.getStyleClass().add("settings-label");
        VBox box = new VBox(2, l);
        if (help != null) box.getChildren().add(Labels.help(help));
        if (control.getAccessibleText() == null) control.setAccessibleText(label);
        box.getChildren().add(control);
        VBox.setMargin(control, new javafx.geometry.Insets(6, 0, 0, 0));
        box.getStyleClass().add("settings-row");
        return box;
    }

    /** A row with no name of its own: a form's buttons, or a line of text. */
    static VBox actions(Node... content) {
        VBox row = new VBox(8, content);
        row.getStyleClass().add("settings-row");
        return row;
    }
}
