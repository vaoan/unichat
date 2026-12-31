package app.unichat.ui;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link Person} does what a hand does, and its checks catch what broke for real: a popup closing as the pointer leaves. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class PersonUiTest {
    private @Nullable Stage stage;
    private @Nullable Person person;
    private final AtomicInteger pressed = new AtomicInteger();
    private final List<String> chosen = new CopyOnWriteArrayList<>();
    private @Nullable Button plain;
    private @Nullable Button hoverOnly;
    private @Nullable Button anchored;
    private @Nullable TextField field;
    private @Nullable HBox row;

    @BeforeEach
    void open() throws Exception {
        PersonWindow.toolkit();
        FxWait.onFx(() -> {
            Button pl = new Button("Plain");
            pl.setOnAction(e -> pressed.incrementAndGet());
            TextField f = new TextField();
            // A row's bar shown only while the pointer is on the row, as a message's hover bar was: its menu anchored to it.
            Button hover = new Button("Hover only");
            HBox r = new HBox(10, new javafx.scene.control.Label("A row"), hover);
            r.setPrefHeight(40);
            hover.visibleProperty().bind(r.hoverProperty());
            hover.setOnAction(e -> menu("hover").show(hover, javafx.geometry.Side.BOTTOM, 0, 0));
            // The same anchored to something that stays: what the fix does.
            Button anchor = new Button("Anchored");
            anchor.setOnAction(e -> menu("anchored").show(anchor, javafx.geometry.Side.BOTTOM, 0, 0));
            anchor.setContextMenu(menu("right"));
            Stage st = new Stage();
            st.setOpacity(0);
            st.setScene(new Scene(new VBox(10, pl, f, r, anchor), 400, 400));
            st.setX(100);
            st.setY(100);
            st.show();
            stage = st;
            plain = pl;
            field = f;
            hoverOnly = hover;
            row = r;
            anchored = anchor;
        });
        FxWait.settled();
        person = new Person();
    }

    private ContextMenu menu(String name) {
        MenuItem one = new MenuItem(name + " one");
        one.setOnAction(e -> chosen.add(name + " one"));
        return new ContextMenu(one, new MenuItem(name + " two"));
    }

    @AfterEach
    void close() throws Exception {
        try {
            if (person != null) person.close();
        } finally {
            FxWait.onFx(() -> {
                for (javafx.stage.Window w : List.copyOf(javafx.stage.Window.getWindows())) if (w instanceof javafx.stage.PopupWindow p) p.hide();
                if (stage != null) stage.close();
            });
        }
    }

    private Person p() {
        return java.util.Objects.requireNonNull(person);
    }

    @Test
    void aPressFiresTheButtonOnceAsTheButtonIsLetGo() throws Exception {
        p().press(java.util.Objects.requireNonNull(plain));
        assertEquals(1, pressed.get());
    }

    @Test
    void aPopupThatClosesAsThePointerLeavesIsCaught() throws Exception {
        p().hover(java.util.Objects.requireNonNull(row));
        Person.Opened menu = p().opens(java.util.Objects.requireNonNull(hoverOnly));
        AssertionError caught = assertThrows(AssertionError.class, menu::staysWhilePointerLeaves);
        assertTrue(String.valueOf(caught.getMessage()).contains("closed as the pointer left"), caught.getMessage());
    }

    @Test
    void aPopupAnchoredToWhatStaysPassesAndClosesWithEsc() throws Exception {
        Person.Opened menu = p().opens(java.util.Objects.requireNonNull(anchored)).staysWhilePointerLeaves();
        assertEquals(List.of("anchored one", "anchored two"), FxWait.fx(menu::texts));
        menu.dismiss();
        assertFalse(FxWait.fx(menu.popup::isShowing));
    }

    /** The pointer onto the menu opened its submenu (a row's "Carpetas"): Esc closes that, then the menu, as a person goes on pressing. */
    @Test
    void aSubmenuOpenedOnTheWayIsClosedFirst() throws Exception {
        Button a = java.util.Objects.requireNonNull(anchored);
        FxWait.onFx(() -> a.setOnAction(e -> new ContextMenu(new javafx.scene.control.Menu("folders", null, new MenuItem("inner")))
                .show(a, javafx.geometry.Side.BOTTOM, 0, 0)));
        Person.Opened menu = p().opens(a).staysWhilePointerLeaves();
        FxWait.until("its submenu opens under the pointer", () -> javafx.stage.Window.getWindows().stream()
                .filter(javafx.stage.Window::isShowing).count() == 3);
        menu.dismiss();
    }

    @Test
    void anItemChosenWithThePointerDoesItsThingAndClosesTheMenu() throws Exception {
        Person.Opened menu = p().opensByRightPress(java.util.Objects.requireNonNull(anchored));
        menu.choose("right one");
        menu.closed();
        assertEquals(List.of("right one"), chosen);
    }

    @Test
    void keysTypeIntoWhatHasTheKeyboardAndTabReachesTheNextControl() throws Exception {
        TextField f = java.util.Objects.requireNonNull(field);
        p().press(f);
        p().type("Hola mundo");
        assertEquals("Hola mundo", FxWait.fx(f::getText));
        p().shortcut(KeyCode.A);
        assertEquals("Hola mundo", FxWait.fx(f::getSelectedText), "the shortcut's A selects it all, on any system");
        p().tabTo(java.util.Objects.requireNonNull(anchored));
        Person.reachable(java.util.Objects.requireNonNull(anchored));
    }

    @Test
    void whatIsThrownOnTheUiThreadFailsThePerson() throws Exception {
        FxWait.onFx(() -> java.util.Objects.requireNonNull(plain).setOnAction(e -> { throw new IllegalStateException("broken"); }));
        p().press(java.util.Objects.requireNonNull(plain));
        AssertionError caught = assertThrows(AssertionError.class, p()::noErrors);
        assertInstanceOf(IllegalStateException.class, caught.getCause());
        p().forget(); // its throw was this test's point
    }
}
