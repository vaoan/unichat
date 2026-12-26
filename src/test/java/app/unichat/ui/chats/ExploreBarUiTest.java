package app.unichat.ui.chats;

import app.unichat.Present;
import app.unichat.model.Chat;
import app.unichat.service.Saving;
import app.unichat.service.TaskLines;
import app.unichat.ui.FxWait;
import app.unichat.ui.TaskBar;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.ProgressBar;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exploring a chat's past shows on top of the window as the core says it; its stop and its chat's link go to the core. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ExploreBarUiTest {
    @Test
    void itShowsWhereItIsHowFarAndStops() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        List<String> pressed = new CopyOnWriteArrayList<>();
        List<String> opened = new CopyOnWriteArrayList<>();
        Stage[] stage = new Stage[1];
        ExploreBar bar = FxWait.fx(() -> {
            ExploreBar b = new ExploreBar();
            b.use(new TaskBar.Hands((task, action) -> pressed.add(task + "/" + action), opened::add));
            stage[0] = new Stage();
            stage[0].setOpacity(0);
            stage[0].setScene(new Scene(b, 800, 120));
            stage[0].show();
            return b;
        });
        FxWait.onFx(() -> bar.show(null));
        assertFalse(FxWait.fx(bar::isVisible), "nothing explored: no bar");

        Instant nov3 = Instant.parse("2026-11-03T15:00:00Z");
        Saving.Exploring e = new Saving.Exploring(true, nov3, false, 8, 2, 120, new Saving.Now(Saving.Doing.DOWNLOADING, nov3, "IMG_3944.MOV", 0.45));
        Chat family = new Chat("!family:demo");
        family.setTitle("Familia");
        FxWait.onFx(() -> bar.show(TaskLines.exploring(List.of("!family:demo"), "!family:demo", family, e, java.time.ZoneId.systemDefault())));
        assertTrue(FxWait.fx(bar::isVisible));
        String text = FxWait.fx(() -> texts(bar).toString());
        assertTrue(text.contains("IMG_3944.MOV") && text.contains("45 %") && text.contains("120 mensajes revisados"), text);
        assertTrue(text.contains("Familia"), "which chat: " + text);
        assertEquals(0.45, FxWait.fx(() -> ((ProgressBar) Present.of(bar.lookup(".progress-bar"))).getProgress()), 1e-9);

        Button stop = FxWait.fx(() -> bar.lookupAll(".button").stream().filter(n -> n instanceof Button b && !(n instanceof Hyperlink)
                && "Detener".equals(b.getText())).map(Button.class::cast).findFirst().orElseThrow());
        assertEquals("Detener la búsqueda en Familia", FxWait.fx(stop::getAccessibleText));
        FxWait.onFx(stop::fire);
        assertEquals(List.of("exploring/stop:!family:demo"), pressed, "told to the core, naming its chat");
        FxWait.onFx(() -> ((Hyperlink) Present.of(bar.lookup(".upload-where"))).fire());
        assertEquals(List.of("!family:demo"), opened, "its chat opens through the core");

        FxWait.onFx(() -> bar.show(null));
        assertFalse(FxWait.fx(bar::isVisible), "over: the bar goes");
        FxWait.onFx(stage[0]::close);
    }

    /** Every text in {@code n}: labels, links, buttons. */
    private static List<String> texts(javafx.scene.Node n) {
        List<String> out = new ArrayList<>();
        if (n instanceof javafx.scene.control.Labeled l) out.add(l.getText());
        if (n instanceof javafx.scene.Parent p) for (javafx.scene.Node c : p.getChildrenUnmodifiable()) out.addAll(texts(c));
        return out;
    }
}
