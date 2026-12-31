package app.unichat.ui.settings;

import app.unichat.Present;
import app.unichat.service.MockChatService;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Control;
import javafx.scene.control.Slider;
import javafx.scene.control.TextInputControl;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every control the core's settings pages draw, on every page, can be reached with Tab and says what it is: the
 * accessibility rule for each one of the controls drawn from the core's items ({@link ItemControls}, {@link CodeActions}).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class SettingsPagesKeyboardUiTest {
    @Test
    void everyControlOfEveryPageIsReachedByTabAndNamed() throws Exception {
        PersonWindow.toolkit();
        MockChatService svc = new MockChatService();
        app.unichat.api.WindowRoles roles = WindowOfItsOwn.of(svc);
        List<String> pages = roles.settings().nav().stream().map(app.unichat.api.SettingsPages.Nav::id).toList();
        List<String> bad = new ArrayList<>();
        Stage owner = FxWait.fx(() -> {
            Stage o = new Stage();
            o.setOpacity(0);
            o.show();
            SettingsWindow.show(o, roles, id -> { });
            return o;
        });
        try {
            for (String page : pages) {
                FxWait.onFx(() -> SettingsWindow.select(page));
                FxWait.settled();
                List<Node> controls = FxWait.fx(() -> Present.of(SettingsWindow.current()).getScene().getRoot().lookupAll("*").stream()
                        .filter(n -> n.getProperties().containsKey(PageView.ITEM) || insideItem(n))
                        .filter(n -> n instanceof ButtonBase || n instanceof Slider || n instanceof TextInputControl)
                        .filter(n -> n.isVisible() && !n.isDisabled()).toList());
                for (Node n : controls) {
                    try {
                        Person.reachable(n);
                    } catch (AssertionError e) {
                        bad.add(page + ": " + describe(n) + ": " + e.getMessage());
                    }
                }
            }
        } finally {
            FxWait.onFx(() -> {
                Present.of(SettingsWindow.current()).close();
                owner.close();
            });
            svc.stop();
        }
        assertTrue(bad.isEmpty(), "not reachable or unnamed:\n" + String.join("\n", bad));
    }

    /** Inside an item's control (a chip of a choice, a code's button), not the window's own frame. */
    private static boolean insideItem(Node n) {
        for (Node p = n.getParent(); p != null; p = p.getParent()) if (p.getProperties().containsKey(PageView.ITEM)) return true;
        return false;
    }

    private static String describe(Node n) {
        return n.getClass().getSimpleName() + " " + (n instanceof Control c ? c.getAccessibleText() : "") + " " + n.getProperties().get(PageView.ITEM);
    }
}
