package app.unichat.ui;

import javafx.scene.Node;
import org.jspecify.annotations.Nullable;

/** What many nodes need done the same way. */
public final class Nodes {
    private Nodes() {}

    /** Shown and taking up room, or neither. */
    public static void show(Node n, boolean on) {
        n.setVisible(on);
        n.setManaged(on);
    }

    /** Has style class {@code cls} only while {@code on}. */
    public static void style(Node n, String cls, boolean on) {
        // Untouched when already so: any change to the classes makes JavaFX apply the CSS to the node again.
        if (n.getStyleClass().contains(cls) == on) return;
        if (on) n.getStyleClass().add(cls);
        else n.getStyleClass().removeAll(cls);
    }

    /** The window {@code n} is in: null before it is in a scene shown in one. */
    public static javafx.stage.@Nullable Window window(Node n) {
        javafx.scene.Scene scene = n.getScene();
        return scene == null ? null : scene.getWindow();
    }

    /** A button Enter fires too, as Space does, while it has the focus (JavaFX gives Enter only to a default button). */
    public static void enterFires(javafx.scene.control.ButtonBase b) {
        b.addEventHandler(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ENTER) {
                b.fire();
                e.consume();
            }
        });
    }

    /**
     * A row's secondary button ({@code accessible}: what a screen reader says; {@code action}: null when set later) that
     * Enter fires too and is never narrower than its text.
     */
    public static javafx.scene.control.Button secondaryButton(String label, String accessible, @Nullable Runnable action) {
        javafx.scene.control.Button b = new javafx.scene.control.Button(label);
        b.getStyleClass().add("secondary-button");
        b.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        b.setAccessibleText(accessible);
        if (action != null) b.setOnAction(e -> action.run());
        enterFires(b);
        return b;
    }
}
