package app.unichat.ui.settings;

import app.unichat.api.SettingsPages;
import app.unichat.api.SettingsPages.Group;
import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.api.SettingsPages.Option;
import app.unichat.api.SettingsPages.Page;
import app.unichat.api.SettingsPages.Range;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Labeled;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A page as the core draws it, in the Java window: each kind its control, named by the core, telling the core what's done. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class PageViewUiTest {
    private @Nullable Stage stage;

    @BeforeAll
    static void toolkit() throws Exception {
        System.setProperty("java.awt.headless", "true");
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
    }

    @AfterEach
    void close() throws Exception {
        FxWait.onFx(() -> {
            if (stage != null) stage.close();
        });
    }

    /** A core that answers the page it is given and writes down what it's told. */
    static class Recorded implements SettingsPages {
        volatile Page page;
        final List<String> told = new java.util.concurrent.CopyOnWriteArrayList<>();
        volatile String answer = "";

        Recorded(Page page) { this.page = page; }

        @Override public List<Nav> nav() { return List.of(new Nav(page.id(), page.title(), true)); }

        @Override public Page page() { return page; }

        @Override public void show(String pageId) { told.add("show " + pageId); }

        @Override public void back() { told.add("back"); }

        @Override public void set(String itemId, String value) { told.add("set " + itemId + "=" + value); }

        @Override public CompletableFuture<String> press(String itemId, String option) {
            told.add("press " + itemId + ":" + option);
            return CompletableFuture.completedFuture(answer);
        }

        @Override public void onChanged(@Nullable Runnable listener) {
            // this page is asked again by the test itself
        }
    }

    private static Item item(String id, Kind kind, String value, List<Option> options) {
        return new Item(id, kind, "Label " + id, "", value, "", options, kind == Kind.SLIDER ? new Range(0, 10, 1) : Range.NONE,
                true, Tone.PLAIN, "Spoken " + id);
    }

    private static Page everyKind() {
        List<Option> two = List.of(new Option("a", "A", "Spoken a", ""), new Option("b", "B", "Spoken b", "#ff0000"));
        List<Item> items = new ArrayList<>();
        for (Kind k : Kind.values()) {
            if (k == Kind.CODE) continue; // the vault's (Task 10)
            String value = switch (k) {
                case TOGGLE -> "true";
                case CHOICE -> "a";
                case SLIDER, PROGRESS -> "0.5";
                default -> "v";
            };
            items.add(item(k.name().toLowerCase(java.util.Locale.ROOT), k, value,
                    k == Kind.CHOICE || k == Kind.MENU || k == Kind.FOLDER ? two : List.of()));
        }
        return new Page("probe", "Probe", "", List.of(new Group("Group", "", false, items)));
    }

    private PageView shown(SettingsPages core) throws InterruptedException {
        return FxWait.fx(() -> {
            PageView v = new PageView(core);
            Stage s = new Stage();
            s.setScene(new Scene(v, 600, 900));
            s.show();
            stage = s;
            return v;
        });
    }

    private static Node control(PageView v, String id) {
        return v.lookupAll("*").stream().filter(n -> id.equals(n.getProperties().get("settings-item"))).findFirst().orElseThrow();
    }

    @Test
    void eachKindIsItsControlWithItsName() throws Exception {
        PageView v = shown(new Recorded(everyKind()));
        FxWait.onFx(() -> {
            for (Kind k : Kind.values()) {
                if (k == Kind.CODE) continue;
                String id = k.name().toLowerCase(java.util.Locale.ROOT);
                Node c = control(v, id);
                assertEquals("Spoken " + id, c.getAccessibleText(), k + " named by the core");
                boolean takes = !List.of(Kind.TEXT, Kind.KEYS, Kind.AVATAR, Kind.PROGRESS, Kind.FOLDER, Kind.CHOICE).contains(k);
                if (takes) assertTrue(c.isFocusTraversable(), k + " is reached with Tab");
            }
            assertInstanceOf(CheckBox.class, control(v, "toggle"));
            assertInstanceOf(TextField.class, control(v, "field"));
            List<String> chips = control(v, "choice").lookupAll(".toggle-button").stream().map(Node::getAccessibleText).toList();
            assertEquals(List.of("Spoken a", "Spoken b"), chips, "each option named by the core");
        });
    }

    /** An ERROR line (a part of the vault that didn't open) is set apart by a bar and bold, never by its colour alone. */
    @Test
    void anErrorLineIsSetApartByMoreThanItsColour() throws Exception {
        Item error = new Item("line", Kind.TEXT, "✗ couldn't be opened", "", "", "", List.of(), Range.NONE, true, Tone.ERROR, "couldn't be opened");
        PageView v = shown(new Recorded(new Page("probe", "Probe", "", List.of(new Group("Group", "", false, List.of(error))))));
        FxWait.onFx(() -> app.unichat.ui.Theme.register(v.getScene()));
        Labeled marked = FxWait.fx(() -> (Labeled) control(v, "line"));
        try {
            for (app.unichat.api.Preferences.Theme theme : List.of(app.unichat.api.Preferences.Theme.LIGHT, app.unichat.api.Preferences.Theme.DARK)) {
                for (app.unichat.api.Preferences.Mode contrast : List.of(app.unichat.api.Preferences.Mode.OFF, app.unichat.api.Preferences.Mode.ON)) {
                    app.unichat.settings.Settings.get().setTheme(theme);
                    app.unichat.settings.Settings.get().setHighContrast(contrast);
                    FxWait.onFx(app.unichat.ui.Theme::applyAll);
                    FxWait.settled();
                    String where = theme + " " + contrast;
                    assertTrue(FxWait.fx(() -> marked.getBorder() != null && !marked.getBorder().getStrokes().isEmpty()), where + ": a bar");
                    assertTrue(FxWait.fx(() -> marked.getFont().getStyle().toLowerCase(java.util.Locale.ROOT).contains("bold")), where + ": bold");
                }
            }
        } finally {
            app.unichat.settings.Settings.get().setTheme(app.unichat.api.Preferences.Theme.SYSTEM);
            app.unichat.settings.Settings.get().setHighContrast(app.unichat.api.Preferences.Mode.SYSTEM);
            FxWait.onFx(app.unichat.ui.Theme::applyAll);
        }
    }

    @Test
    void aToggleSetsAndAButtonPresses() throws Exception {
        Recorded core = new Recorded(everyKind());
        PageView v = shown(core);
        FxWait.onFx(() -> {
            ((CheckBox) control(v, "toggle")).fire();
            ((Button) control(v, "button")).fire();
            ((TextField) control(v, "field")).setText("typed");
        });
        assertEquals(List.of("set toggle=false", "press button:", "set field=typed"), core.told);
    }

    @Test
    void whatAPressAnswersIsCopied() throws Exception {
        Recorded core = new Recorded(everyKind());
        core.answer = "copy me";
        PageView v = shown(core);
        FxWait.onFx(() -> {
            Clipboard.getSystemClipboard().clear();
            ((Button) control(v, "button")).fire();
        });
        FxWait.until("the answer on the clipboard", () -> "copy me".equals(Clipboard.getSystemClipboard().getString()));
    }

    @Test
    void whatTheCoreRefusesIsSaidUnderThePage() throws Exception {
        Recorded core = new Recorded(everyKind()) {
            @Override public void set(String itemId, String value) { throw new IllegalArgumentException("refused here"); }
        };
        PageView v = shown(core);
        FxWait.onFx(() -> ((CheckBox) control(v, "toggle")).fire());
        FxWait.onFx(() -> assertTrue(v.lookupAll(".settings-error").stream()
                .anyMatch(n -> n instanceof Labeled l && "refused here".equals(l.getText()))));
    }

    @Test
    void theBackButtonShowsOnlyInAStep() throws Exception {
        Recorded core = new Recorded(everyKind());
        PageView v = shown(core);
        FxWait.onFx(() -> assertNull(v.lookup("#settings-back"), "a page has no back"));
        core.page = new Page("probe", "A step", "Back", List.of());
        FxWait.onFx(v::refresh);
        FxWait.onFx(() -> {
            Node back = v.lookup("#settings-back");
            assertNotNull(back, "a step has one");
            ((ButtonBase) back).fire();
        });
        assertEquals(List.of("back"), core.told);
    }

    @Test
    void aNewerValueKeepsWhatIsBeingTyped() throws Exception {
        Recorded core = new Recorded(everyKind());
        PageView v = shown(core);
        FxWait.onFx(() -> {
            TextField f = (TextField) control(v, "field");
            f.requestFocus();
            f.setText("being typed");
        });
        Page p = core.page;
        List<Item> newer = p.groups().getFirst().items().stream()
                .map(i -> "field".equals(i.id()) || "toggle".equals(i.id())
                        ? new Item(i.id(), i.kind(), i.label(), i.help(), "toggle".equals(i.id()) ? "false" : "from the core", i.detail(),
                        i.options(), i.range(), i.enabled(), i.tone(), i.a11y()) : i)
                .toList();
        core.page = new Page(p.id(), p.title(), p.back(), List.of(new Group("Group", "", false, newer)));
        FxWait.onFx(v::refresh);
        FxWait.onFx(() -> {
            assertEquals("being typed", ((TextField) control(v, "field")).getText(), "what is typed stays");
            assertFalse(((CheckBox) control(v, "toggle")).isSelected(), "the rest shows the core's");
            assertTrue(control(v, "field").isFocused(), "the focus stays");
        });
        assertFalse(core.told.contains("set toggle=false"), "showing the core's value tells it nothing: " + Arrays.toString(core.told.toArray()));
    }

    /** A key saved changes the page (a "remove" button, a "saved" line): the one being typed keeps its text and focus. */
    @Test
    void aPageRedrawnWhileTypingKeepsWhatIsTyped() throws Exception {
        Recorded core = new Recorded(everyKind());
        PageView v = shown(core);
        FxWait.onFx(() -> {
            PasswordField f = (PasswordField) control(v, "secret");
            f.requestFocus();
            f.setText("abc");
        });
        Page p = core.page;
        List<Item> more = new ArrayList<>(p.groups().getFirst().items().stream()
                .map(i -> "secret".equals(i.id()) ? new Item(i.id(), i.kind(), i.label(), "A key is saved", "", i.detail(), i.options(),
                        i.range(), i.enabled(), i.tone(), i.a11y()) : i).toList());
        more.add(item("removeKey", Kind.BUTTON, "", List.of()));
        core.page = new Page(p.id(), p.title(), p.back(), List.of(new Group("Group", "", false, more)));
        FxWait.onFx(v::refresh);
        FxWait.onFx(() -> {
            PasswordField f = (PasswordField) control(v, "secret");
            assertEquals("abc", f.getText(), "what is typed stays when the page is drawn again");
            assertTrue(f.isFocused(), "the focus stays");
        });
        assertEquals(List.of("set secret=abc"), core.told, "drawing it again tells the core nothing");
    }

    /** {@code every} with its secret's value {@code value}, as the core sends it: {@code HELD} or "". */
    private static Page secretAs(Page every, String value) {
        return new Page(every.id(), every.title(), every.back(), List.of(new Group("Group", "", false,
                every.groups().getFirst().items().stream().map(i -> "secret".equals(i.id()) ? new Item(i.id(), i.kind(), i.label(),
                        i.help(), value, i.detail(), i.options(), i.range(), i.enabled(), i.tone(), i.a11y()) : i).toList())));
    }

    /** A secret the core holds keeps what was typed when the page is drawn again; once it holds nothing, it shows empty. */
    @Test
    void aSecretTypedStaysWhileTheCoreHoldsIt() throws Exception {
        Page every = everyKind();
        Recorded core = new Recorded(secretAs(every, ""));
        PageView v = shown(core);
        FxWait.onFx(() -> {
            PasswordField f = (PasswordField) control(v, "secret");
            f.requestFocus();
            f.setText("abc");
            control(v, "field").requestFocus(); // on to "type it again"
        });
        core.page = secretAs(every, SettingsPages.HELD);
        FxWait.onFx(v::refresh);
        FxWait.onFx(() -> assertEquals("abc", ((PasswordField) control(v, "secret")).getText(), "the core holds it: never emptied on screen"));
        Page held = secretAs(every, SettingsPages.HELD);
        List<Group> more = new ArrayList<>(held.groups());
        more.add(new Group("Said", "", false, List.of(item("said", Kind.TEXT, "", List.of())))); // a press's line: another shape
        core.page = new Page(held.id(), held.title(), held.back(), more);
        FxWait.onFx(v::refresh);
        FxWait.onFx(() -> assertEquals("abc", ((PasswordField) control(v, "secret")).getText(), "redrawn whole, still held: kept"));
        core.page = secretAs(every, "");
        FxWait.onFx(v::refresh);
        FxWait.onFx(() -> assertEquals("", ((PasswordField) control(v, "secret")).getText(), "it holds nothing (sent, or dropped): empty"));
    }
}
