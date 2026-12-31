package app.unichat.ui.settings;

import app.unichat.Present;
import app.unichat.api.SettingsPages.Group;
import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.api.SettingsPages.Option;
import app.unichat.api.SettingsPages.Page;
import app.unichat.api.SettingsPages.Range;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.support.Opening;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Labeled;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.net.URI;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Each kind of control a settings page draws for the core's items, pressed as a person does: the pointer onto it, pressed
 * and let go; what it tells the core (or the computer) is what the item says.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class SettingsItemsPressUiTest {
    private static final List<Option> TWO = List.of(new Option("a", "A", "Spoken a", ""), new Option("b", "B", "Spoken b", "#ff0000"));
    private static final String HELP = "https://example.org/help";

    private @Nullable Stage stage;
    private @Nullable Person person;
    private PageViewUiTest.@Nullable Recorded core;
    private @Nullable PageView view;

    private static Item item(String id, Kind kind, String value, String detail, List<Option> options) {
        return new Item(id, kind, "Label " + id, "", value, detail, options, kind == Kind.SLIDER ? new Range(0, 10, 1) : Range.NONE,
                true, Tone.PLAIN, "Spoken " + id);
    }

    private static Page page() {
        List<Item> items = List.of(item("toggle", Kind.TOGGLE, "true", "", List.of()), item("choice", Kind.CHOICE, "a", "", TWO),
                item("slider", Kind.SLIDER, "0", "", List.of()), item("button", Kind.BUTTON, "", "", List.of()),
                item("menu", Kind.MENU, "", "", TWO), item("link", Kind.LINK, "", HELP, List.of()));
        return new Page("probe", "Probe", "Volver", List.of(new Group("Group", "", false, items)));
    }

    /** {@code p} with item {@code id}'s value {@code value}, as the core answers once it's set. */
    private static Page valued(Page p, String id, String value) {
        List<Group> groups = p.groups().stream().map(g -> new Group(g.title(), g.help(), g.section(), g.items().stream()
                .map(i -> i.id().equals(id) ? new Item(i.id(), i.kind(), i.label(), i.help(), value, i.detail(), i.options(), i.range(),
                        i.enabled(), i.tone(), i.a11y()) : i).toList())).toList();
        return new Page(p.id(), p.title(), p.back(), groups);
    }

    @BeforeEach
    void open() throws Exception {
        PersonWindow.toolkit();
        PageViewUiTest.Recorded c = new PageViewUiTest.Recorded(page()) {
            @Override public void set(String itemId, String value) {
                super.set(itemId, value);
                page = valued(page, itemId, value); // the core holds it: the page drawn again shows it
            }
        };
        core = c;
        view = FxWait.fx(() -> {
            PageView v = new PageView(c);
            stage = shown(v);
            return v;
        });
        FxWait.settled();
        person = new Person();
    }

    private static Stage shown(Parent root) {
        Stage s = new Stage();
        s.setOpacity(0);
        s.setScene(new Scene(root, 600, 800));
        s.setX(0);
        s.setY(100);
        s.show();
        return s;
    }

    @AfterEach
    void close() throws Exception {
        try {
            if (person != null) person.close();
        } finally {
            FxWait.onFx(() -> { if (stage != null) stage.close(); });
        }
    }

    private Person p() { return Present.of(person); }

    private List<String> told() { return Present.of(core).told; }

    private Node control(String id) throws InterruptedException {
        PageView v = Present.of(view);
        return FxWait.fx(() -> v.lookupAll("*").stream().filter(n -> id.equals(n.getProperties().get(PageView.ITEM))).findFirst().orElseThrow());
    }

    /** The node inside {@code in} whose text, or accessible text, is {@code text}. */
    private static Node named(Node in, String text) throws InterruptedException {
        return FxWait.fx(() -> ((Parent) in).lookupAll("*").stream().filter(n -> text.equals(n.getAccessibleText())
                || (n instanceof Labeled l && text.equals(l.getText()))).findFirst().orElseThrow());
    }

    @Test
    @Covers("settings/ItemControls.java:c")
    void aSwitchPressedTellsTheCoreItsNewValue() throws Exception {
        Node toggle = control("toggle");
        Person.reachable(toggle);
        p().press(toggle);
        assertEquals(List.of("set toggle=false"), told());
    }

    @Test
    @Covers({"settings/ItemControls.java:b", "settings/ItemControls.java:b#2"})
    void aChipAndAColourPressedChooseTheirOption() throws Exception {
        Node choice = control("choice");
        Node swatch = named(choice, "Spoken b");
        Node chip = named(choice, "Spoken a");
        Person.reachable(swatch);
        Person.reachable(chip);
        p().press(swatch);
        assertEquals(List.of("set choice=b"), told());
        assertTrue(FxWait.fx(() -> ((ToggleButton) swatch).isSelected()), "the colour is the one chosen");
        p().press(chip);
        assertEquals(List.of("set choice=b", "set choice=a"), told());
        assertTrue(FxWait.fx(() -> ((ToggleButton) chip).isSelected() && !((ToggleButton) swatch).isSelected()), "one chosen at a time");
    }

    @Test
    @Covers("settings/ItemControls.java:s.setOnMouseReleased")
    void aSliderPressedWhereThePersonWantsItTellsTheCoreWhenLetGo() throws Exception {
        Node slider = control("slider");
        Person.reachable(slider);
        p().press(slider); // its middle: half way along
        assertTrue(told().stream().anyMatch(t -> t.startsWith("set slider=") && Double.parseDouble(t.substring("set slider=".length())) > 2),
                "the value where it was pressed told: " + told());
    }

    @Test
    @Covers("settings/ItemControls.java:b#3")
    void aButtonPressedIsTheCoresPress() throws Exception {
        Node button = control("button");
        Person.reachable(button);
        p().press(button);
        assertEquals(List.of("press button:"), told());
    }

    @Test
    @Covers({"settings/ItemControls.java:m", "settings/ItemControls.java:mi"})
    void aMenuStaysOpenWhileThePointerGoesToItsOptionAndTellsTheOneChosen() throws Exception {
        Node menu = control("menu");
        Person.reachable(menu);
        p().opens(menu).staysWhilePointerLeaves().dismiss();
        assertEquals(List.of(), told(), "closed with Esc: nothing chosen");
        Person.Opened open = p().opens(menu).staysWhilePointerLeaves();
        assertEquals(List.of("A", "B"), FxWait.fx(open::texts));
        open.choose("B");
        open.closed();
        assertEquals(List.of("press menu:b"), told());
    }

    @Test
    @Covers("settings/ItemControls.java:h")
    void aLinkPressedOpensItsAddressInTheBrowser() throws Exception {
        CompletableFuture<URI> browsed = new CompletableFuture<>();
        Opening.Browser was = Opening.browser();
        Opening.browseWith(browsed::complete);
        try {
            Node link = control("link");
            Person.reachable(link);
            p().press(link);
            assertEquals(URI.create(HELP), browsed.get());
        } finally {
            Opening.browseWith(was);
        }
    }

    @Test
    @Covers("settings/PageView.java:back")
    void backGoesBackInTheCore() throws Exception {
        Node back = FxWait.fx(() -> Present.of(Present.of(view).lookup("#settings-back")));
        Person.reachable(back);
        p().press(back);
        assertEquals(List.of("back"), told());
    }

    /** A folder's buttons open this window's own chooser: the item they were pressed for is the one asked about. */
    @Test
    @Covers("settings/ItemControls.java:b#4")
    void aFolderButtonAsksForAFolderForItsItem() throws Exception {
        Item folder = item("downloads", Kind.FOLDER, "/tmp", "", List.of(new Option("choose", "Elegir", "Elegir la carpeta", "")));
        List<String> asked = new CopyOnWriteArrayList<>();
        ItemControls.Acts acts = new ItemControls.Acts() {
            @Override public void set(String id, String value) { asked.add("set " + id); }

            @Override public void press(String id, String option) { asked.add("press " + id); }

            @Override public void open(String address) { asked.add("open " + address); }

            @Override public void chooseFolder(Item it) { asked.add("folder " + it.id()); }
        };
        Node box = FxWait.fx(() -> {
            VBox root = new VBox(ItemControls.of(folder, acts).node());
            Present.of(stage).setScene(new Scene(root, 600, 800));
            return root;
        });
        FxWait.settled();
        Node choose = named(box, "Elegir la carpeta");
        Person.reachable(choose);
        p().press(choose);
        assertEquals(List.of("folder downloads"), asked);
    }

    /** A recovery code's actions (copy, save, print) are its own buttons: Copy puts the code on the clipboard and says so. */
    @Test
    @Covers("settings/CodeActions.java:b")
    void aCodesCopyPressedPutsItOnTheClipboard() throws Exception {
        String code = "AAAA-BBBB-CCCC-DDDD";
        Item it = new Item("vault.code", Kind.CODE, "Your code", "", code, "The file", List.of(new Option("copy", "Copiar", "Copiar", "")),
                Range.NONE, true, Tone.PLAIN, "Your code");
        List<String> clip = new CopyOnWriteArrayList<>();
        CodeActions.Clip was = CodeActions.clipboard;
        CodeActions.clipboard = new CodeActions.Clip() {
            @Override public void put(String text) { clip.add(text); }

            @Override public @Nullable String now() { return clip.isEmpty() ? null : clip.getLast(); }

            @Override public void clear() { clip.clear(); }
        };
        try {
            Node box = FxWait.fx(() -> {
                VBox root = new VBox(ItemControls.of(it, NOTHING).node());
                Present.of(stage).setScene(new Scene(root, 600, 800));
                return root;
            });
            FxWait.settled();
            Button copy = (Button) named(box, "Copiar");
            Person.reachable(copy);
            p().press(copy);
            assertEquals(List.of(code), clip);
        } finally {
            FxWait.onFx(() -> Present.of(stage).setScene(new Scene(new VBox(), 10, 10))); // the code's box leaves, as a page does
            CodeActions.clipboard = was;
        }
    }

    private static final ItemControls.Acts NOTHING = new ItemControls.Acts() {
        @Override public void set(String id, String value) { throw new AssertionError("set " + id); }

        @Override public void press(String id, String option) { throw new AssertionError("press " + id); }

        @Override public void open(String address) { throw new AssertionError("open " + address); }

        @Override public void chooseFolder(Item folder) { throw new AssertionError("folder"); }
    };
}
