package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.api.Core;
import app.unichat.api.ImageProtection;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.control.RadioButton;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "Foto protegida contra IA" from the clip's menu, its sheet used with the pointer: a level picked, cancelled, or chosen. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class CloakPressUiTest {
    private @Nullable PersonWindow window;
    private @Nullable ImageProtection was;

    @BeforeEach
    void open() throws Exception {
        was = Core.protection();
        Core.use(new CloakSendUiTest.Fake(true, false)); // installable, idle: the sheet opens
        window = PersonWindow.open();
    }

    @AfterEach
    void close() throws Exception {
        try {
            if (window != null) window.close();
        } finally {
            if (was != null) Core.use(was);
        }
    }

    private PersonWindow w() {
        return Present.of(window);
    }

    private Person p() {
        return w().person;
    }

    /** The clip's menu, its protected photo chosen with the pointer: the sheet of levels. */
    private Node sheet() throws InterruptedException {
        Person.Opened menu = p().opens(w().control(I18n.t("composer.attach")));
        menu.choose(I18n.t("composer.attach.protected"));
        menu.closed();
        return w().find(".folder-dialog");
    }

    private boolean sheetShown() throws InterruptedException {
        return FxWait.fx(() -> w().view.lookup(".folder-dialog") != null);
    }

    private RadioButton level(String id) throws InterruptedException {
        return (RadioButton) w().control(I18n.t("cloak.level." + id));
    }

    @Test
    @Covers({"timeline/Composer.java:attachMenu.item", "timeline/CloakSend.java:open.r", "timeline/CloakSend.java:open.cancel"})
    void aLevelIsPickedWithThePointerAndCancelClosesTheSheet() throws Exception {
        sheet();
        RadioButton light = level("LIGHT");
        Person.reachable(light);
        p().press(light);
        assertTrue(FxWait.fx(light::isSelected), "the level pressed is the one chosen");
        RadioButton medium = level("MEDIUM");
        assertFalse(FxWait.fx(medium::isSelected), "and only that one");
        Node cancel = w().control(I18n.t("folders.dialog.cancel"));
        Person.reachable(cancel);
        p().press(cancel);
        FxWait.until("the sheet goes", () -> !sheetShown());
    }

    /** The headless platform has no file chooser: choosing asks for one (it throws there) once the sheet has gone. */
    @Test
    @Covers("timeline/CloakSend.java:open.go")
    void chooseClosesTheSheetAndAsksForThePicture() throws Exception {
        sheet();
        Node go = w().control(I18n.t("cloak.choose"));
        Person.reachable(go);
        p().press(go);
        FxWait.until("the sheet goes", () -> !sheetShown());
        List<Throwable> thrown = p().takeErrors();
        assertEquals(1, thrown.size(), "only the file chooser the headless platform lacks: " + thrown);
        assertTrue(thrown.getFirst() instanceof UnsupportedOperationException
                        && java.util.Arrays.stream(thrown.getFirst().getStackTrace()).anyMatch(e -> e.getMethodName().equals("showOpenDialog")),
                "the picture's chooser was asked for: " + thrown.getFirst());
    }
}
