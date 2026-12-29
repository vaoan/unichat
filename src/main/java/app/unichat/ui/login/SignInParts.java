package app.unichat.ui.login;

import app.unichat.api.SignIns;
import app.unichat.ui.Clipboards;
import app.unichat.ui.Icons;
import app.unichat.ui.Labels;
import app.unichat.ui.Nodes;
import app.unichat.support.I18n;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import java.util.List;
import java.util.function.Consumer;

/**
 * The pieces of a sign-in screen as this window draws them, each from the core's view ({@link SignIns.View}): a field's
 * input by its kind, what is shown to scan or type, and the choices. What a bridge or a bot wrote is put in as text.
 */
final class SignInParts {
    /** About how wide a QR is drawn, in pixels. */
    private static final int QR_SIZE = 260;

    private SignInParts() {}

    /** Where field {@code f} is answered: a list to choose from, a box to type in, or a long one. */
    static Node input(SignIns.Field f) {
        if (f.input() == SignIns.Input.CHOICE) {
            ComboBox<String> cb = new ComboBox<>();
            cb.getItems().setAll(f.options());
            cb.setValue(f.initial().isEmpty() && !f.options().isEmpty() ? f.options().getFirst() : f.initial());
            cb.setAccessibleText(f.label());
            cb.setId("field-" + f.id());
            return cb;
        }
        TextInputControl t = switch (f.input()) {
            case PASSWORD -> new PasswordField();
            case LONG_TEXT -> {
                TextArea area = new TextArea();
                area.setWrapText(true);
                area.setPrefRowCount(4);
                yield area;
            }
            default -> new TextField();
        };
        t.getStyleClass().add("login-field");
        if (f.input() == SignIns.Input.CODE) t.getStyleClass().add("login-code-input");
        t.setText(f.initial());
        t.setPromptText(f.placeholder());
        t.setAccessibleText(f.label());
        t.setId("field-" + f.id());
        return t;
    }

    /** What is in {@code input} now. */
    static String value(Node input) {
        if (input instanceof ComboBox<?> cb) return cb.getValue() == null ? "" : String.valueOf(cb.getValue());
        return input instanceof TextInputControl t ? t.getText() : "";
    }

    /** What the person scans or types elsewhere: the QR drawn from its modules, a picture of one, or a code to copy. */
    static Node shown(SignIns.Shown s) {
        VBox box = new VBox(8);
        SignIns.Qr qr = s.qr();
        java.nio.file.Path picture = s.picture();
        Image image = qr != null ? qr(qr) : picture != null ? new Image(picture.toUri().toString(), QR_SIZE, QR_SIZE, true, true) : null;
        if (image != null) {
            ImageView view = new ImageView(image);
            view.setAccessibleText(s.a11y());
            view.setAccessibleRole(AccessibleRole.IMAGE_VIEW);
            StackPane boxed = new StackPane(view);
            boxed.getStyleClass().add("qr-box");
            boxed.setMaxWidth(Region.USE_PREF_SIZE);
            box.getChildren().add(boxed);
        }
        if (!s.text().isEmpty()) {
            Label code = new Label(s.text());
            code.getStyleClass().add(s.kind() == SignIns.Shown.Kind.EMOJI ? "login-emoji" : "login-code");
            code.setAccessibleText(s.a11y());
            code.setWrapText(true);
            HBox row = new HBox(12, code);
            row.setAlignment(Pos.CENTER_LEFT);
            if (!s.copy().isEmpty()) {
                Button copy = new Button(s.copy());
                copy.getStyleClass().add("secondary-button");
                copy.setOnAction(e -> Clipboards.copy(s.text()));
                copy.getProperties().put(SignInPane.FIELD, "copy");
                row.getChildren().add(copy);
            }
            box.getChildren().add(row);
        }
        if (!s.note().isEmpty()) box.getChildren().add(Labels.help(s.note()));
        return box;
    }

    /** The QR as black modules on white, about {@link #QR_SIZE} px (whole pixels per module). */
    static WritableImage qr(SignIns.Qr m) {
        int scale = Math.max(1, QR_SIZE / Math.max(1, m.size()));
        int side = m.size() * scale;
        WritableImage img = new WritableImage(Math.max(1, side), Math.max(1, side));
        PixelWriter w = img.getPixelWriter();
        for (int y = 0; y < side; y++) {
            String row = m.rows().get(y / scale);
            for (int x = 0; x < side; x++) w.setColor(x, y, row.charAt(x / scale) == '1' ? Color.BLACK : Color.WHITE);
        }
        return img;
    }

    /**
     * The choices, those under "More options" behind a toggle; {@code onChoose} hears the one pressed. Busy, none can be
     * pressed.
     */
    static Node choices(List<SignIns.Choice> choices, boolean busy, Consumer<SignIns.Choice> onChoose, boolean moreOpen,
                        Consumer<Boolean> toggled) {
        VBox list = new VBox(8);
        VBox more = new VBox(8);
        for (SignIns.Choice c : choices) (c.more() ? more : list).getChildren().add(choice(c, busy, onChoose));
        if (!more.getChildren().isEmpty()) {
            Button toggle = new Button();
            toggle.getStyleClass().add("link-button");
            toggle.getProperties().put(SignInPane.FIELD, "more");
            Consumer<Boolean> show = open -> {
                Nodes.show(more, open);
                toggle.setText(I18n.t(open ? "login.pane.fewerOptions" : "login.pane.moreOptions"));
            };
            show.accept(moreOpen);
            toggle.setOnAction(e -> {
                boolean open = !more.isVisible();
                show.accept(open);
                toggled.accept(open);
            });
            list.getChildren().addAll(toggle, more);
        }
        return list;
    }

    private static Node choice(SignIns.Choice c, boolean busy, Consumer<SignIns.Choice> onChoose) {
        boolean can = c.enabled() && !busy;
        if (c.look() == SignIns.Look.CARD) return card(c, can, onChoose);
        Button b = new Button(c.title());
        b.getStyleClass().add(switch (c.look()) {
            case PRIMARY -> "primary-button";
            case LINK -> "link-button";
            default -> "secondary-button";
        });
        b.setWrapText(true);
        b.setMaxWidth(Double.MAX_VALUE);
        b.setAccessibleText(a11y(c));
        b.setDisable(!can);
        b.getProperties().put(SignInPane.CHOICE, c.id());
        b.setOnAction(e -> onChoose.accept(c));
        Nodes.enterFires(b);
        if (c.detail().isEmpty()) return b;
        return new VBox(4, b, Labels.help(c.detail()));
    }

    /**
     * A whole-width card that wraps its text (a Button's graphic can't follow the width): focusable, announced as a
     * button, and pressed by click, Enter or Space.
     */
    private static Node card(SignIns.Choice c, boolean can, Consumer<SignIns.Choice> onChoose) {
        Label title = new Label(c.title());
        title.getStyleClass().add("settings-label");
        title.setWrapText(true);
        title.setMaxWidth(Double.MAX_VALUE); // the card's width: at its own (a short name, "X") Linux cut it to "…" at 160 %
        VBox text = new VBox(2, title);
        if (!c.detail().isEmpty()) text.getChildren().add(Labels.help(c.detail()));
        text.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox card = new HBox(12, text);
        if (!c.badge().isEmpty()) {
            Label badge = new Label(c.badge());
            badge.getStyleClass().addAll("status-pill", "ok");
            badge.setMinWidth(Region.USE_PREF_SIZE);
            card.getChildren().add(badge);
        }
        Node arrow = Icons.icon(Icons.BACK, 14);
        arrow.setRotate(180);
        card.getChildren().add(arrow);
        card.setAlignment(Pos.CENTER_LEFT);
        card.getStyleClass().addAll("picker-row", "login-choice");
        card.setFocusTraversable(can);
        card.setDisable(!can);
        card.setAccessibleRole(AccessibleRole.BUTTON);
        card.setAccessibleText(a11y(c));
        card.setCursor(Cursor.HAND);
        card.getProperties().put(SignInPane.CHOICE, c.id());
        card.setOnMouseClicked(e -> onChoose.accept(c));
        card.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.SPACE) {
                e.consume();
                onChoose.accept(c);
            }
        });
        return card;
    }

    private static String a11y(SignIns.Choice c) {
        return c.a11y().isEmpty() ? c.title() : c.a11y();
    }

    /** A status line, with a spinner while something is on its way. */
    static Node status(String text, boolean busy) {
        Label line = Labels.help(text);
        line.setAccessibleRole(AccessibleRole.TEXT);
        if (!busy) return line;
        javafx.scene.control.ProgressIndicator spinner = new javafx.scene.control.ProgressIndicator();
        spinner.setMaxSize(16, 16);
        spinner.setAccessibleText(text);
        HBox row = new HBox(8, spinner, line);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** The lines to read, numbered. */
    static Node lines(List<String> lines) {
        VBox box = new VBox(6);
        for (int i = 0; i < lines.size(); i++) {
            Label l = Labels.help((i + 1) + ". " + lines.get(i));
            l.getStyleClass().setAll("label", "login-step-line");
            box.getChildren().add(l);
        }
        return box;
    }

    /** The heading's style, wrapping. */
    static Label heading(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("wizard-instructions");
        l.setWrapText(true);
        return l;
    }
}
