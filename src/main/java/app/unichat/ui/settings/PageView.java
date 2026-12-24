package app.unichat.ui.settings;

import app.unichat.api.ItemActions;
import app.unichat.api.SettingsPages;
import app.unichat.api.SettingsPages.Group;
import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Page;
import app.unichat.ui.Browser;
import app.unichat.ui.Clipboards;
import app.unichat.ui.Labels;
import app.unichat.ui.settings.ItemControls.Control;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * A settings page as the core draws it ({@link SettingsPages#page}), for this window: every item by its kind, its back
 * button in a step, and what the core refused said under it. Asked again, a page of the same items only shows their new
 * values (what is being typed stays); another page is drawn anew, the focus kept on the item it was on.
 */
public final class PageView extends VBox implements ItemControls.Acts {
    /** The property each item's control holds its id in. */
    public static final String ITEM = "settings-item";

    /** What a page view draws and tells: a settings page, or a group of items in a sign-in. */
    public interface Source extends ItemActions {
        /** The page to draw now. */
        Page page();

        /** The page's back button was pressed. */
        void back();

        /** A window's settings as the core draws them. */
        static Source of(SettingsPages settings) {
            return new Source() {
                @Override public Page page() { return settings.page(); }

                @Override public void back() { settings.back(); }

                @Override public void set(String itemId, String value) { settings.set(itemId, value); }

                @Override public CompletableFuture<String> press(String itemId, String option) { return settings.press(itemId, option); }
            };
        }
    }

    private final Source source;
    private final Runnable changed;
    private final Label error = new Label();
    private @Nullable Page shown;
    private final Map<String, Control> controls = new HashMap<>();

    public PageView(SettingsPages settings) { this(Source.of(settings), null); }

    /** {@code changed}: what draws again after the person did something here (by itself, {@link #refresh}). */
    public PageView(SettingsPages settings, @Nullable Runnable changed) { this(Source.of(settings), changed); }

    /** The page {@code source} gives, drawn again by {@code changed} after the person did something here. */
    public PageView(Source source, @Nullable Runnable changed) {
        super(16);
        this.source = source;
        this.changed = changed != null ? changed : this::refresh;
        getStyleClass().add("settings-page");
        error.getStyleClass().add("settings-error");
        error.setWrapText(true);
        refresh();
    }

    /** Asks the core for the page again and shows it. UI thread. */
    public void refresh() {
        Page p = source.page();
        Page before = shown;
        if (before != null && shape(before).equals(shape(p))) {
            for (Group g : p.groups()) {
                for (Item i : g.items()) {
                    Control c = controls.get(i.id());
                    if (c != null) c.update().accept(i);
                }
            }
            shown = p;
            return;
        }
        String focused = focusedItem();
        Map<String, String> typed = typed(p, focused);
        draw(p);
        typed.forEach((id, text) -> {
            Control now = controls.get(id);
            Item item = itemOf(p, id);
            if (now != null && item != null) now.update().accept(new Item(item.id(), item.kind(), item.label(), item.help(), text,
                    item.detail(), item.options(), item.range(), item.enabled(), item.tone(), item.a11y()));
        });
        Control now = focused == null ? null : controls.get(focused);
        if (now != null) now.node().requestFocus();
    }

    /**
     * What stays typed across a page of another shape: the field being typed in (a key saved draws the page again, with
     * its field empty), and every secret the core still holds (it never sends the text back).
     */
    private Map<String, String> typed(Page p, @Nullable String focused) {
        Map<String, String> typed = new HashMap<>();
        controls.forEach((id, c) -> {
            if (!(c.node() instanceof javafx.scene.control.TextInputControl t)) return;
            Item item = itemOf(p, id);
            boolean held = t instanceof javafx.scene.control.PasswordField && item != null && SettingsPages.HELD.equals(item.value());
            if (id.equals(focused) || held) typed.put(id, t.getText());
        });
        return typed;
    }

    private static @Nullable Item itemOf(Page p, String id) {
        for (Group g : p.groups()) {
            for (Item i : g.items()) if (i.id().equals(id)) return i;
        }
        return null;
    }

    /** The page shown now. */
    public @Nullable Page shown() { return shown; }

    private void draw(Page p) {
        shown = p;
        controls.clear();
        List<Node> nodes = new ArrayList<>();
        if (!p.back().isEmpty()) {
            Button back = new Button(p.back());
            back.getStyleClass().add("secondary-button");
            back.setId("settings-back");
            back.setOnAction(e -> act(source::back));
            back.setDefaultButton(false);
            nodes.add(back);
        }
        for (Group g : p.groups()) nodes.add(group(g));
        error.setText("");
        nodes.add(error);
        VBox page = SettingsForm.page(p.title(), nodes.toArray(new Node[0]));
        getChildren().setAll(page.getChildren());
    }

    private Node group(Group g) {
        if (g.section()) {
            Label l = new Label(g.title());
            l.getStyleClass().add("settings-section-title");
            return l;
        }
        List<Node> rows = new ArrayList<>();
        for (Item i : g.items()) rows.add(row(i));
        if (!g.help().isEmpty()) rows.addFirst(Labels.help(g.help()));
        if (g.title().isEmpty()) {
            VBox box = new VBox(0, rows.toArray(new Node[0]));
            box.getStyleClass().add("settings-group");
            return box;
        }
        return SettingsForm.group(g.title(), rows.toArray(new Node[0]));
    }

    private Node row(Item i) {
        Control c = ItemControls.of(i, this);
        c.node().getProperties().put(ITEM, i.id());
        controls.put(i.id(), c);
        String help = i.help().isEmpty() ? null : i.help();
        return switch (i.kind()) {
            case TOGGLE, CHOICE, SLIDER, FIELD, SECRET, MENU -> SettingsForm.row(i.label(), help, c.node());
            case AREA, FOLDER -> SettingsForm.stacked(i.label(), help, c.node());
            default -> help == null ? SettingsForm.actions(c.node()) : SettingsForm.actions(c.node(), Labels.help(help));
        };
    }

    @Override
    public void set(String id, String value) {
        act(() -> source.set(id, value));
    }

    @Override
    public void press(String id, String option) {
        error.setText("");
        try {
            var _ = source.press(id, option).whenComplete((copy, e) -> Platform.runLater(() -> {
                changed.run();
                if (e != null) said(e);
                else if (!copy.isEmpty()) Clipboards.copy(copy);
            }));
        } catch (RuntimeException e) {
            said(e);
        }
    }

    @Override
    public void open(String address) { Browser.open(address); }

    @Override
    public void chooseFolder(Item folder) {
        DirectoryChooser dc = new DirectoryChooser();
        dc.setTitle(folder.label());
        if (!folder.value().isEmpty() && Files.isDirectory(Path.of(folder.value()))) dc.setInitialDirectory(Path.of(folder.value()).toFile());
        File f = dc.showDialog(getScene() == null ? null : getScene().getWindow());
        if (f != null) set(folder.id(), f.getAbsolutePath());
    }

    private void act(Runnable r) {
        error.setText("");
        try {
            r.run();
            changed.run();
        } catch (RuntimeException e) {
            said(e);
        }
    }

    private void said(Throwable e) {
        Throwable cause = e instanceof java.util.concurrent.CompletionException && e.getCause() != null ? e.getCause() : e;
        error.setText(cause.getMessage() == null ? cause.toString() : cause.getMessage());
    }

    private @Nullable String focusedItem() {
        Node n = getScene() == null ? null : getScene().getFocusOwner();
        while (n != null) {
            Object id = n.getProperties().get(ITEM);
            if (id instanceof String s) return s;
            n = n.getParent();
        }
        return null;
    }

    /** The page without its items' values: two pages of the same shape differ only in what each item holds. */
    private static Page shape(Page p) {
        List<Group> groups = new ArrayList<>();
        for (Group g : p.groups()) {
            groups.add(new Group(g.title(), g.help(), g.section(), g.items().stream()
                    .map(i -> new Item(i.id(), i.kind(), i.kind() == SettingsPages.Kind.BUTTON || i.kind() == SettingsPages.Kind.TEXT
                            ? "" : i.label(), i.help(), "", i.detail(), i.options(), i.range(), i.enabled(), i.tone(), ""))
                    .toList()));
        }
        return new Page(p.id(), p.title(), p.back(), groups);
    }
}
