package app.unichat.ui.settings;

import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Option;
import app.unichat.ui.Chips;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;

/**
 * One JavaFX control per kind of item the core draws ({@link app.unichat.api.SettingsPages.Kind}), named for a screen
 * reader by the item's {@code a11y}, and how each shows a newer value of the same item without being made again (a
 * field being typed in keeps what is typed).
 */
final class ItemControls {
    /** What the person does with a control, told to the core (or the computer, for a link and a folder). */
    interface Acts {
        void set(String id, String value);

        void press(String id, String option);

        void open(String address);

        void chooseFolder(Item folder);

        /** How many presses were told so far: a press uses up what was typed in a secret, which then shows empty. */
        default long presses() { return 0; }
    }

    /** A control and how it shows a newer value. */
    record Control(Node node, Consumer<Item> update) {}

    private ItemControls() {}

    static Control of(Item it, Acts acts) {
        Control c = switch (it.kind()) {
            case TOGGLE -> toggle(it, acts);
            case CHOICE -> choice(it, acts);
            case SLIDER -> slider(it, acts);
            case FIELD -> text(new TextField(), it, acts);
            case SECRET -> text(new PasswordField(), it, acts);
            case AREA -> area(it, acts);
            case BUTTON -> button(it, acts);
            case MENU -> menu(it, acts);
            case LINK -> link(it, acts);
            case PROGRESS -> progress(it);
            case KEYS -> keys(it);
            case AVATAR -> avatar(it);
            case FOLDER -> folder(it, acts);
            case CODE -> CodeActions.of(it);
            case TEXT -> line(it);
        };
        Node n = c.node();
        n.setAccessibleText(it.a11y());
        n.setDisable(!it.enabled());
        return c;
    }

    private static Control toggle(Item it, Acts acts) {
        CheckBox c = new CheckBox();
        c.getStyleClass().add("switch");
        c.setSelected(Boolean.parseBoolean(it.value()));
        boolean[] quiet = {false};
        c.selectedProperty().addListener((o, a, b) -> {
            if (!quiet[0]) acts.set(it.id(), Boolean.toString(b));
        });
        return new Control(c, now -> {
            quiet[0] = true;
            c.setSelected(Boolean.parseBoolean(now.value()));
            quiet[0] = false;
        });
    }

    private static Control choice(Item it, Acts acts) {
        ToggleGroup tg = new ToggleGroup();
        FlowPane box = new FlowPane(6, 6);
        box.setPrefWrapLength(240); // wraps instead of widening the page
        for (Option o : it.options()) {
            ToggleButton b;
            if (o.color().isEmpty()) {
                b = Chips.sticky(o.label(), tg, o.id().equals(it.value()), () -> acts.set(it.id(), o.id()));
            } else {
                b = new ToggleButton();
                b.getStyleClass().add("accent-swatch");
                b.setToggleGroup(tg);
                b.setSelected(o.id().equals(it.value()));
                b.setStyle("-swatch: " + o.color() + ";"); // the CSS draws the ring around it
                b.setTooltip(new Tooltip(o.label()));
                b.setOnAction(e -> {
                    if (!b.isSelected()) b.setSelected(true); // one is always chosen
                    acts.set(it.id(), o.id());
                });
            }
            b.setUserData(o.id());
            b.setAccessibleText(o.a11y());
            box.getChildren().add(b);
        }
        return new Control(box, now -> tg.getToggles().forEach(t -> t.setSelected(now.value().equals(t.getUserData()))));
    }

    private static Control slider(Item it, Acts acts) {
        Slider s = new Slider(it.range().min(), it.range().max(), number(it.value()));
        s.setBlockIncrement(it.range().step());
        s.setPrefWidth(200);
        s.setMinWidth(160);
        s.setMaxWidth(220);
        Runnable send = () -> acts.set(it.id(), Double.toString(s.getValue()));
        s.valueChangingProperty().addListener((o, a, changing) -> {
            if (!changing) send.run();
        });
        s.setOnMouseReleased(e -> send.run());
        s.setOnKeyReleased(e -> send.run()); // keyboard users change it with arrows: every step applies
        return new Control(s, now -> {
            if (!s.isValueChanging() && !s.isFocused()) s.setValue(number(now.value()));
        });
    }

    private static Control text(TextInputControl field, Item it, Acts acts) {
        field.setText(it.value());
        field.setPromptText(it.detail());
        if (field instanceof TextField f) f.setPrefColumnCount(16);
        boolean[] quiet = {false};
        field.textProperty().addListener((o, a, b) -> {
            if (!quiet[0]) acts.set(it.id(), b);
        });
        long[] pressed = {acts.presses()};
        return new Control(field, now -> {
            String shown = now.value();
            if (field.isFocused()) return;
            if (field instanceof PasswordField) {
                // A secret's value is always "": a refresh never empties what was typed, a press (which used it) does;
                // a value given is the typed text kept across a new shape (PageView).
                boolean pressedSince = acts.presses() != pressed[0];
                pressed[0] = acts.presses();
                if (shown.isEmpty() && !pressedSince) return;
            }
            if (field.getText().equals(shown)) return;
            quiet[0] = true;
            field.setText(shown);
            quiet[0] = false;
        });
    }

    private static Control area(Item it, Acts acts) {
        TextArea a = new TextArea();
        a.setWrapText(true);
        a.setPrefRowCount(6);
        return text(a, it, acts);
    }

    private static Control button(Item it, Acts acts) {
        Button b = new Button(it.label());
        b.getStyleClass().add(switch (it.tone()) {
            case DANGER -> "danger-button";
            case PRIMARY -> "primary-button";
            default -> "secondary-button";
        });
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setOnAction(e -> acts.press(it.id(), ""));
        return new Control(b, now -> b.setText(now.label()));
    }

    private static Control menu(Item it, Acts acts) {
        MenuButton m = new MenuButton(it.label());
        m.getStyleClass().add("secondary-button");
        for (Option o : it.options()) {
            MenuItem mi = new MenuItem(o.label());
            mi.setOnAction(e -> acts.press(it.id(), o.id()));
            m.getItems().add(mi);
        }
        return new Control(m, now -> { });
    }

    private static Control link(Item it, Acts acts) {
        Hyperlink h = new Hyperlink(it.label());
        h.setTooltip(new Tooltip(it.detail())); // the address is shown before it is opened
        h.setOnAction(e -> acts.open(it.detail()));
        return new Control(h, now -> { });
    }

    private static Control progress(Item it) {
        ProgressBar p = new ProgressBar(fraction(it.value()));
        p.setMaxWidth(Double.MAX_VALUE);
        return new Control(p, now -> p.setProgress(fraction(now.value())));
    }

    private static Control keys(Item it) {
        Label k = new Label(it.value());
        k.getStyleClass().add("kbd");
        k.setMinWidth(Region.USE_PREF_SIZE);
        Label does = new Label(it.label());
        does.setWrapText(true);
        HBox row = new HBox(24, k, does);
        row.getStyleClass().add("settings-keys");
        return new Control(row, now -> { });
    }

    private static Control avatar(Item it) {
        Label a = new Label(it.value());
        a.getStyleClass().add("settings-avatar");
        a.setStyle("-fx-background-color: " + it.detail() + ";");
        a.setMinSize(64, 64);
        return new Control(a, now -> a.setText(now.value()));
    }

    private static Control folder(Item it, Acts acts) {
        Label where = new Label(it.value());
        where.setWrapText(true);
        FlowPane buttons = new FlowPane(8, 6);
        for (Option o : it.options()) {
            Button b = new Button(o.label());
            b.getStyleClass().add("secondary-button");
            b.setAccessibleText(o.a11y());
            // This window chooses a folder with the system's own dialog; the core checks the path it sends.
            b.setOnAction(e -> acts.chooseFolder(it));
            buttons.getChildren().add(b);
        }
        return new Control(new VBox(6, where, buttons), now -> where.setText(now.value()));
    }

    private static Control line(Item it) {
        Label l = new Label(it.label());
        l.setWrapText(true);
        l.setMinHeight(Region.USE_PREF_SIZE);
        l.getStyleClass().add(switch (it.tone()) {
            case HELP -> "settings-help";
            case OK -> "settings-ok";
            case WARNING -> "settings-warning";
            case ERROR -> "settings-error";
            default -> "settings-line";
        });
        return new Control(l, now -> l.setText(now.label()));
    }

    private static double number(String v) {
        try {
            return Double.parseDouble(v);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** A fraction from 0 to 1, or the bar's "unknown" for "". */
    private static double fraction(String v) {
        return v.isEmpty() ? ProgressBar.INDETERMINATE_PROGRESS : number(v);
    }
}
