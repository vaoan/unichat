package app.unichat.ui.settings;

import app.unichat.Present;
import app.unichat.api.SettingsPages;
import app.unichat.api.WindowRoles;
import app.unichat.service.MockChatService;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonStage;
import javafx.scene.Node;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes' list of pages, chosen from as a person does: pressed with the pointer, then moved through with the arrows. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class SettingsNavPressUiTest {
    @Test
    @Covers("settings/SettingsWindow.java:show.nav.getSelectionModel")
    void aPageChosenInTheListByPointerOrArrowsIsShown() throws Exception {
        MockChatService svc = new MockChatService();
        WindowRoles roles = WindowOfItsOwn.of(svc);
        List<SettingsPages.Nav> pages = roles.settings().nav();
        assertTrue(pages.size() >= 3, "pages to move through: " + pages);
        PersonStage owner = PersonStage.show(FxWait.fx(StackPane::new), 400, 300);
        FxWait.onFx(() -> SettingsWindow.show(owner.stage, roles, id -> { }));
        try {
            FxWait.settled();
            ListView<?> nav = (ListView<?>) Present.of(FxWait.fx(() -> Present.of(SettingsWindow.current()).getScene().getRoot().lookup(".settings-nav")));
            Person p = owner.person;
            Node second = Present.of(FxWait.fx(() -> cell(nav, 1)));
            Person.reachable(nav);
            p.press(second);
            FxWait.until("the second page shown", () -> roles.settings().page().id().equals(pages.get(1).id()));
            p.keys(KeyCode.DOWN);
            FxWait.until("↓ the next page shown", () -> roles.settings().page().id().equals(pages.get(2).id()));
            p.keys(KeyCode.UP);
            FxWait.until("↑ back to the second", () -> roles.settings().page().id().equals(pages.get(1).id()));
            assertEquals(pages.get(1).id(), FxWait.fx(() -> roles.settings().page().id()));
        } finally {
            FxWait.onFx(() -> Present.of(SettingsWindow.current()).close());
            owner.close();
            svc.stop();
        }
    }

    private static Node cell(ListView<?> nav, int index) {
        for (Node n : nav.lookupAll(".list-cell")) if (n instanceof ListCell<?> c && c.getIndex() == index && !c.isEmpty()) return c;
        throw new AssertionError("no row " + index);
    }
}
