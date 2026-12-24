package app.unichat.ui.settings;

import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.api.SettingsPages.Option;
import app.unichat.api.SettingsPages.Range;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Labeled;
import javafx.scene.control.TextArea;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Java window's recovery code: shown in two lines, copied, saved, printed, and taken off the clipboard once it goes. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class CodeActionsUiTest {
    private static final String CODE = "AAAA-BBBB-CCCC-DDDD-EEEE-FFFF-GGGG-HHHH";
    private static final Item ITEM = new Item("vault.code", Kind.CODE, "Your code", "", CODE, "The file: " + CODE,
            List.of(new Option("copy", "Copy", "Copy", ""), new Option("save", "Save", "code.txt", ""), new Option("print", "Print", "Print", "")),
            Range.NONE, true, Tone.PLAIN, "Your code");
    /** A code takes nothing back to the core: what it does is the window's. */
    private static final ItemControls.Acts NOTHING = new ItemControls.Acts() {
        @Override public void set(String id, String value) { throw new AssertionError("set " + id); }

        @Override public void press(String id, String option) { throw new AssertionError("press " + id); }

        @Override public void open(String address) { throw new AssertionError("open " + address); }

        @Override public void chooseFolder(Item folder) { throw new AssertionError("folder"); }
    };
    @TempDir
    Path dir;
    private @Nullable Stage stage;
    private final VBox root = new VBox();
    /** What the clipboard holds, as the control put it there or the person copied over it. */
    private volatile @Nullable String clip;
    private final List<String> printed = new ArrayList<>();
    private final List<String> offeredNames = new ArrayList<>();
    @SuppressWarnings("NullAway.Init") // the @BeforeEach keeps them, the @AfterEach puts them back
    private BiFunction<javafx.stage.@Nullable Window, String, @Nullable File> saveWas;
    @SuppressWarnings("NullAway.Init") // the same
    private BiPredicate<javafx.stage.@Nullable Window, String> printWas;
    @SuppressWarnings("NullAway.Init") // the same
    private CodeActions.Clip clipWas;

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

    @BeforeEach
    void seams() throws Exception {
        saveWas = CodeActions.saveTo;
        printWas = CodeActions.printer;
        clipWas = CodeActions.clipboard;
        CodeActions.saveTo = (w, name) -> {
            offeredNames.add(name);
            return dir.resolve(name).toFile();
        };
        CodeActions.printer = (w, text) -> printed.add(text);
        CodeActions.clipboard = new CodeActions.Clip() {
            @Override public void put(String text) { clip = text; }

            @Override public @Nullable String now() { return clip; }

            @Override public void clear() { clip = null; }
        };
        FxWait.onFx(() -> {
            root.getChildren().add(ItemControls.of(ITEM, NOTHING).node());
            stage = new Stage();
            stage.setScene(new Scene(root, 600, 300));
            stage.show();
        });
    }

    @AfterEach
    void back() throws Exception {
        CodeActions.saveTo = saveWas;
        CodeActions.printer = printWas;
        CodeActions.clipboard = clipWas;
        FxWait.onFx(() -> {
            if (stage != null) stage.close();
        });
    }

    private List<Node> showing() {
        List<Node> out = new ArrayList<>();
        walk(root, out);
        return out;
    }

    private static void walk(Node n, List<Node> out) {
        out.add(n);
        if (n instanceof Parent p) for (Node c : p.getChildrenUnmodifiable()) walk(c, out);
    }

    private void click(String text) throws InterruptedException {
        FxWait.onFx(() -> showing().stream().filter(n -> n instanceof ButtonBase b && text.equals(b.getText())).map(n -> (ButtonBase) n)
                .findFirst().orElseThrow(() -> new AssertionError("no button " + text)).fire());
    }

    private boolean says(String text) {
        return showing().stream().anyMatch(n -> n instanceof Labeled l && l.isVisible() && text.equals(l.getText()));
    }

    private void gone() throws InterruptedException {
        FxWait.onFx(() -> root.getChildren().clear()); // the page drawn again without it, or closed
    }

    @Test
    void aCodeIsCopiedSavedPrintedAndTakenOffTheClipboardAfter() throws Exception {
        TextArea shown = FxWait.fx(() -> (TextArea) root.lookup(".text-area.vault-code"));
        assertFalse(FxWait.fx(shown::isEditable), "selectable, never changed by a stray key");
        assertEquals("AAAA-BBBB-CCCC-DDDD-\nEEEE-FFFF-GGGG-HHHH", FxWait.fx(shown::getText), "two lines, so 160 % text never cuts it");
        assertEquals("Copy", FxWait.fx(() -> showing().stream().filter(n -> n instanceof ButtonBase).findFirst().orElseThrow().getAccessibleText()));

        click("Copy");
        assertEquals(CODE, clip);
        assertTrue(FxWait.fx(() -> says(I18n.t("settings.vault.code.copied"))));
        click("Save");
        assertEquals(List.of("code.txt"), offeredNames, "the core's name for the file");
        assertEquals("The file: " + CODE, Files.readString(dir.resolve("code.txt")));
        if (dir.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(dir.resolve("code.txt"))),
                    "nobody else on this computer reads it");
        }
        assertTrue(FxWait.fx(() -> says(I18n.t("settings.vault.code.saved", "code.txt"))));
        click("Print");
        assertEquals(List.of("The file: " + CODE), printed, "through the system's dialog");
        assertTrue(FxWait.fx(() -> says(I18n.t("settings.vault.code.printed"))));

        gone();
        assertNull(clip, "the code gone: never left on the clipboard");
    }

    @Test
    void whatThePersonCopiedOverTheCodeIsLeftOnTheClipboard() throws Exception {
        click("Copy");
        clip = "algo suyo"; // pasted somewhere, then something else copied
        gone();
        assertEquals("algo suyo", clip, "never theirs to empty");
    }

    @Test
    void aSaveCancelledSaysNothingAndOneThatFailsSaysSo() throws Exception {
        CodeActions.saveTo = (w, name) -> null;
        click("Save");
        assertFalse(FxWait.fx(() -> showing().stream().anyMatch(n -> n instanceof Labeled l && l.isVisible() && l.getStyleClass().contains("settings-help")
                && !l.getText().isEmpty())), "cancelled: nothing said");
        Path taken = Files.createDirectories(dir.resolve("taken"));
        Files.writeString(taken.resolve("inside"), "a folder where the file would go");
        CodeActions.saveTo = (w, name) -> taken.toFile();
        click("Save");
        assertTrue(FxWait.fx(() -> says(I18n.t("settings.vault.code.notSaved"))));
        CodeActions.printer = (w, text) -> false;
        click("Print");
        assertTrue(FxWait.fx(() -> says(I18n.t("settings.vault.code.notPrinted"))));
    }
}
