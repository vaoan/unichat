package app.unichat.ui;

import app.unichat.api.Bars;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The update bar draws the core's line ({@link Bars#update}): its download opens the line's page, its cross dismisses. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class UpdateBarUiTest {
    @BeforeAll
    static void toolkit() throws InterruptedException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    @Test
    void theCoresLineShowsItsDownloadOpensItsPageAndItsCrossDismisses() throws Exception {
        Bars.UpdateLine line = new Bars.UpdateLine("Unichat 1.5.0 está disponible", "Descargar", "Descargar Unichat 1.5.0",
                "Ahora no", "https://example.invalid/1.5.0");
        AtomicInteger dismissed = new AtomicInteger();
        String[] opened = new String[1];
        Stage[] stage = new Stage[1];
        UpdateBar bar = FxWait.fx(() -> {
            UpdateBar b = new UpdateBar(dismissed::incrementAndGet, u -> opened[0] = u);
            stage[0] = new Stage();
            stage[0].setOpacity(0);
            stage[0].setScene(new Scene(b, 500, 120));
            stage[0].show();
            return b;
        });
        try {
            assertFalse(FxWait.fx(bar::isVisible), "nothing to say: no bar");
            FxWait.onFx(() -> bar.show(line));
            assertTrue(FxWait.fx(bar::isVisible), "a line shows");
            assertTrue(FxWait.fx(() -> bar.lookupAll(".label").stream().anyMatch(n -> line.text().equals(((Label) n).getText()))),
                    "it says the core's line");
            assertEquals(line.text(), FxWait.fx(bar::getAccessibleText));
            List<Node> buttons = FxWait.fx(() -> List.copyOf(bar.lookupAll(".button")));
            assertEquals(line.downloadA11y(), FxWait.fx(() -> buttons.getFirst().getAccessibleText()));
            FxWait.onFx(() -> ((Button) buttons.getFirst()).fire());
            assertEquals(line.address(), opened[0], "download opens the line's page");
            assertEquals(line.dismiss(), FxWait.fx(() -> buttons.getLast().getAccessibleText()));
            FxWait.onFx(() -> ((Button) buttons.getLast()).fire());
            assertEquals(1, dismissed.get(), "the cross tells the core");
            FxWait.onFx(() -> bar.show(null));
            assertFalse(FxWait.fx(bar::isVisible), "the core says nothing more: the bar goes");
        } finally {
            FxWait.onFx(stage[0]::close);
        }
    }
}
