package app.unichat.ui.chats;

import app.unichat.api.WindowState;
import app.unichat.service.Folder;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The folders, pressed as a person does: the new folder's question answered, turned down and left; in a folder and back. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class FoldersPressUiTest {
    private final MockChatService svc = new MockChatService();
    private @Nullable PersonWindow w;

    @BeforeEach
    void open() throws Exception {
        w = PersonWindow.open(svc, PersonWindow.FAMILY);
        PersonWindow pw = w();
        pw.person.press(ChatsPress.rail(pw, I18n.t("rail.folders")));
        FxWait.until("the folders show", () -> ChatsPress.place(pw).view() == WindowState.View.FOLDERS);
    }

    @AfterEach
    void close() throws Exception {
        if (w != null) w.close();
    }

    private PersonWindow w() {
        return app.unichat.Present.of(w);
    }

    /** The folders' "New folder", pressed: its question in the overlay. */
    private Node askNewFolder() throws InterruptedException {
        Node create = w().find("new folder", n -> n.getStyleClass().contains("folder-new"));
        Person.reachable(create);
        w().person.press(create);
        FxWait.until("the question shows", () -> ChatsPress.overlayOpen(w()));
        return w().find("the name's field", n -> n instanceof TextField && ChatsPress.inside(n, "overlay"));
    }

    private Button sheetButton(String text) throws InterruptedException {
        return (Button) w().find(text, n -> n instanceof Button b && text.equals(b.getText()) && ChatsPress.inside(n, "overlay"));
    }

    private List<String> names() {
        return svc.folders().stream().map(Folder::name).toList();
    }

    @Test
    @Covers({"chats/FolderView.java:FolderView.create", "chats/AskSheet.java:ask.confirm"})
    void aNewFolderIsMadeWithTheNameTyped() throws Exception {
        Node field = askNewFolder();
        assertTrue(FxWait.fx(field::isFocused), "the keyboard is in the name's field");
        w().person.type("Casa");
        Button make = sheetButton(I18n.t("folders.dialog.create"));
        Person.reachable(make);
        w().person.press(make);
        FxWait.until("the folder is made", () -> names().contains("Casa"));
        FxWait.until("the question went", () -> !ChatsPress.overlayOpen(w()));
    }

    @Test
    @Covers("chats/AskSheet.java:ask.field.setOnAction")
    void enterInTheNamesFieldMakesTheFolder() throws Exception {
        askNewFolder();
        w().person.type("Viajes");
        w().person.keys(javafx.scene.input.KeyCode.ENTER);
        FxWait.until("the folder is made", () -> names().contains("Viajes"));
        FxWait.until("the question went", () -> !ChatsPress.overlayOpen(w()));
    }

    @Test
    @Covers("chats/AskSheet.java:ask.cancel")
    void cancelTurnsTheQuestionDownAndMakesNothing() throws Exception {
        askNewFolder();
        w().person.type("Nada");
        Button cancel = sheetButton(I18n.t("folders.dialog.cancel"));
        Person.reachable(cancel);
        w().person.press(cancel);
        FxWait.until("the question went", () -> !ChatsPress.overlayOpen(w()));
        assertFalse(names().contains("Nada"), String.valueOf(names()));
    }

    @Test
    @Covers("MainView.java:dressOverlayAndToast.overlay.setOnMouseClicked")
    void aPressBesideTheQuestionClosesItAndMakesNothing() throws Exception {
        askNewFolder();
        w().person.type("Fuera");
        Node card = w().find("the question's card", n -> n.getParent() != null && n.getParent().getStyleClass().contains("overlay"));
        Person p = w().person;
        // On the overlay, outside the card: the window's top left, under the dimmed screen.
        javafx.geometry.Bounds b = FxWait.fx(() -> card.localToScreen(card.getBoundsInLocal()));
        p.moveTo(b.getMinX() - 20, b.getMinY() - 20);
        Node overlay = w().find(".overlay");
        javafx.geometry.Bounds o = FxWait.fx(() -> overlay.localToScreen(overlay.getBoundsInLocal()));
        assertTrue(o.contains(b.getMinX() - 20, b.getMinY() - 20), "the point is on the overlay");
        p.pressHere();
        FxWait.until("the question went", () -> !ChatsPress.overlayOpen(w()));
        assertFalse(names().contains("Fuera"), String.valueOf(names()));
    }

    @Test
    @Covers("chats/FolderView.java:FolderView.folders.back")
    void aFolderPressedOpensAndBackGoesToTheNames() throws Exception {
        svc.createFolder("Trabajo");
        Node folder = ChatsPress.rowTitled(w(), ".folder-list", "Trabajo");
        w().person.press(folder);
        FxWait.until("inside the folder", () -> ChatsPress.place(w()).folderId() != null);
        Node back = w().control(I18n.t("folders.back"));
        Person.reachable(back);
        w().person.press(back);
        FxWait.until("back at the names", () -> ChatsPress.place(w()).folderId() == null);
        assertEquals(WindowState.View.FOLDERS, ChatsPress.place(w()).view());
    }
}
