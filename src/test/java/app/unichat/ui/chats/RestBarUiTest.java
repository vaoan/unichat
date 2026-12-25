package app.unichat.ui.chats;

import app.unichat.service.ArchiveWaking.Step;
import app.unichat.service.ArchiveWaking.Waking;
import app.unichat.service.TaskLines;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Waking shows on top as the core says it (its moments are the core's: {@code service/TasksTest}): what it's doing,
 * N of M, then "Al día". The person can reach it with the keyboard and hear it, and nothing is cut at 160 %.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class RestBarUiTest {
    private static void toolkit() throws InterruptedException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    private RestBar show(double px) throws InterruptedException {
        return show(px, false);
    }

    private RestBar show(double px, boolean contrast) throws InterruptedException {
        return FxWait.fx(() -> {
            RestBar b = new RestBar();
            VBox root = new VBox(b);
            root.getStyleClass().add("root");
            if (contrast) root.getStyleClass().add("contrast");
            root.setStyle("-fx-font-size: " + px + "px;");
            Scene scene = new Scene(root, 900, 200);
            scene.getStylesheets().add(RestBarUiTest.class.getResource("/app/unichat/css/app.css").toExternalForm());
            Stage stage = new Stage();
            stage.setOpacity(0);
            stage.setScene(scene);
            stage.show();
            return b;
        });
    }

    private static void set(RestBar bar, Waking w, boolean upToDate) throws InterruptedException {
        FxWait.onFx(() -> bar.show(TaskLines.waking(w, upToDate)));
    }

    private static void close(RestBar bar) throws InterruptedException {
        FxWait.onFx(() -> bar.getScene().getWindow().hide());
    }

    @Test
    void wakingShowsWhatHowFarThenUpToDate() throws Exception {
        toolkit();
        RestBar bar = show(13);
        FxWait.onFx(() -> bar.show(null));
        assertFalse(FxWait.fx(bar::isVisible), "nothing woke: no bar");

        set(bar, new Waking(Step.CHATS, 200, 3699), false);
        assertTrue(FxWait.fx(bar::isVisible));
        assertTrue(FxWait.fx(() -> texts(bar).contains("200 de 3699")));
        assertTrue(FxWait.fx(() -> texts(bar).contains("Reactivando lo archivado de Discord: recibiendo todo de nuevo…")));
        assertTrue(FxWait.fx(() -> texts(bar).contains("Chats poniéndose al día")));
        assertEquals(200.0 / 3699, FxWait.fx(() -> ((ProgressBar) bar.lookup(".progress-bar")).getProgress()), 1e-9);
        assertTrue(FxWait.fx(bar::isFocusTraversable), "reachable with Tab");
        String heard = FxWait.fx(bar::getAccessibleText);
        assertTrue(heard.contains("Reactivando") && heard.contains("200 de 3699"), "a screen reader says it all: " + heard);

        set(bar, new Waking(Step.DONE, 3699, 3699), true);
        assertTrue(FxWait.fx(() -> texts(bar).contains("Al día")));
        assertTrue(FxWait.fx(() -> bar.getAccessibleText().contains("Al día")));
        FxWait.onFx(() -> bar.show(null));
        assertFalse(FxWait.fx(bar::isVisible), "the core says nothing more: it goes");
        close(bar);
    }

    @Test
    void aServerOpenedInTheArchiveAndACatchUpThatFailedAreSaid() throws Exception {
        toolkit();
        RestBar bar = show(13);
        set(bar, new Waking(Step.SERVER, 0, 0, "Furry Moonfest"), false);
        assertEquals(List.of("Reactivando Furry Moonfest: recibiendo todo de nuevo…"), FxWait.fx(() -> texts(bar)), "no count for a server");
        assertTrue(FxWait.fx(() -> bar.getAccessibleText().contains("Furry Moonfest")));

        set(bar, new Waking(Step.RETRYING, 100, 3699), false);
        assertTrue(FxWait.fx(() -> texts(bar).contains("No se pudo terminar de ponerse al día: se intentará de nuevo en breve")));
        assertTrue(FxWait.fx(() -> texts(bar).contains("100 de 3699")));
        close(bar);
    }

    @Test
    void nothingIsCutAt160PercentNorInHighContrast() throws Exception {
        toolkit();
        for (boolean contrast : List.of(false, true)) cutNothing(contrast);
    }

    private void cutNothing(boolean contrast) throws InterruptedException {
        RestBar bar = show(21, contrast);
        set(bar, new Waking(Step.CHATS, 3699, 3699), false);
        FxWait.settled();
        for (Node n : FxWait.fx(() -> List.copyOf(bar.lookupAll(".label")))) {
            Labeled l = (Labeled) n;
            String full = FxWait.fx(l::getText);
            if (!FxWait.fx(l::isVisible) || full == null || full.isEmpty()) continue;
            Text drawn = (Text) FxWait.fx(() -> l.lookup(".text"));
            assertEquals(full.replace("\n", ""), FxWait.fx(drawn::getText).replace("\n", ""), "cut at 160 %");
        }
        close(bar);
    }

    /** Every text in {@code n}. */
    private static List<String> texts(Node n) {
        List<String> out = new ArrayList<>();
        if (n instanceof Labeled l && l.isVisible()) out.add(l.getText());
        if (n instanceof javafx.scene.Parent p) for (Node c : p.getChildrenUnmodifiable()) if (c.isVisible()) out.addAll(texts(c));
        return out;
    }
}
