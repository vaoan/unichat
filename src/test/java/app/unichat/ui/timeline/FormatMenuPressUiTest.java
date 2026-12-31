package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.model.RoomFeatures;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.KeyCode;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;

import static app.unichat.ui.timeline.ComposerHands.box;
import static app.unichat.ui.timeline.ComposerHands.selected;
import static app.unichat.ui.timeline.ComposerHands.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The message box's right-click menu, used with the pointer: it stays while the pointer goes onto it, each item does what
 * it says on the box, and a format from its submenu wraps what's selected as the core does.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class FormatMenuPressUiTest {
    private @Nullable PersonWindow window;
    private @Nullable TextArea box;

    @BeforeEach
    void open() throws Exception {
        window = PersonWindow.open();
        box = box(w());
        p().press(b());
        p().type("hola mundo");
    }

    @AfterEach
    void close() throws Exception {
        if (window != null) window.close();
    }

    private PersonWindow w() {
        return Present.of(window);
    }

    private Person p() {
        return w().person;
    }

    private TextArea b() {
        return Present.of(box);
    }

    /** The menu opened with a right-click on the box's text (inside what's selected, so it stays selected). */
    private Person.Opened menu() throws InterruptedException {
        Node drawn = Present.of(FxWait.<@Nullable Node, RuntimeException>fx(() -> b().lookup(".text")));
        return p().opensByRightPress(drawn);
    }

    /** Chooses {@code key}'s item of the menu with the pointer: it closes as it does it. */
    private void choose(String key) throws InterruptedException {
        Person.Opened m = menu();
        m.choose(I18n.t(key));
        m.closed();
    }

    @Test
    @Covers({"timeline/FormatMenu.java:composer.menu.selectAll", "timeline/FormatMenu.java:composer.menu.copy",
            "timeline/FormatMenu.java:composer.menu.cut", "timeline/FormatMenu.java:composer.menu.paste",
            "timeline/FormatMenu.java:composer.menu.undo", "timeline/FormatMenu.java:composer.menu.redo",
            "timeline/FormatMenu.java:composer.menu.delete"})
    void eachItemDoesWhatItSaysOnTheBox() throws Exception {
        Person.Opened first = menu().staysWhilePointerLeaves();
        first.dismiss();
        assertEquals("hola mundo", text(b()), "Esc closed it and changed nothing");

        choose("composer.menu.selectAll");
        assertEquals("hola mundo", selected(b()));
        choose("composer.menu.copy");
        assertEquals("hola mundo", FxWait.fx(() -> Clipboard.getSystemClipboard().getString()));
        assertEquals("hola mundo", text(b()), "copying leaves the text");
        choose("composer.menu.cut");
        assertEquals("", text(b()), "cut takes it out");
        assertEquals("hola mundo", FxWait.fx(() -> Clipboard.getSystemClipboard().getString()));
        choose("composer.menu.paste");
        assertEquals("hola mundo", text(b()), "and pasted back");
        choose("composer.menu.undo");
        assertEquals("", text(b()), "undo takes the paste back");
        choose("composer.menu.redo");
        assertEquals("hola mundo", text(b()), "redo does it again");
        choose("composer.menu.selectAll");
        choose("composer.menu.delete");
        assertEquals("", text(b()), "delete takes what's selected");
    }

    @Test
    @Covers("timeline/FormatMenu.java:m")
    void aFormatFromTheSubmenuWrapsWhatsSelectedAsTheCoreDoes() throws Exception {
        FxWait.onFx(() -> Present.of(w().svc.chat(PersonWindow.FAMILY)).setFeatures(RoomFeatures.parse(new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree("{\"formatting\":{\"bold\":2,\"italic\":2,\"strikethrough\":2}}"))));
        for (int i = 0; i < "mundo".length(); i++) p().keys(KeyCode.SHIFT, KeyCode.LEFT);
        assertEquals("mundo", selected(b()));
        Person.Opened m = menu();
        p().hover(item(I18n.t("composer.menu.format"))); // the submenu opens beside it
        String bold = I18n.t("composer.format.bold");
        FxWait.until("the formats' submenu", () -> itemOrNull(bold) != null);
        p().press(item(bold));
        m.closed();
        String expected = app.unichat.service.WindowViews.of(w().svc).composing().box("format-menu-press")
                .format(PersonWindow.FAMILY, "BOLD", "hola mundo", 5, 10).text();
        assertEquals(expected, text(b()));
        assertTrue(!expected.equals("hola mundo"), "bold is offered here");
    }

    private Node item(String text) throws InterruptedException {
        return Present.of(FxWait.<@Nullable Node, RuntimeException>fx(() -> itemOrNull(text)));
    }

    /** The drawn item {@code text} of any menu showing (the box's or its submenu). */
    private static @Nullable Node itemOrNull(String text) {
        for (Window win : List.copyOf(Window.getWindows())) {
            if (!(win instanceof ContextMenu c) || !c.isShowing()) continue;
            for (Node n : c.getScene().getRoot().lookupAll(".menu-item")) {
                if (n.getProperties().get(MenuItem.class) instanceof MenuItem mi && text.equals(mi.getText())) return n;
            }
        }
        return null;
    }
}
