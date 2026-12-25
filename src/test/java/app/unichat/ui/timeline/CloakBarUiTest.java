package app.unichat.ui.timeline;

import app.unichat.ui.FxWait;
import app.unichat.api.ImageProtection;
import app.unichat.api.Protection;
import app.unichat.api.ProtectionLevel;
import javafx.application.Platform;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The protection bar shows its texts whole, at the usual size and at 160 %. {@code -Dunichat.barShot=<prefix>} saves it. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class CloakBarUiTest {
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
    void nothingIsCutAtAnyTextSize() throws Exception {
        Fake job = new Fake();
        // Linux's fonts are wider than the Mac's: "falta menos de un minuto" lost its end there, in CI only. A wide font
        // here shows it on any system.
        for (String font : List.of("System", "Monospaced")) for (double px : List.of(13.0, 21.0)) {
            CloakBar bar = FxWait.fx(() -> {
                CloakBar b = new CloakBar(job);
                Stage stage = new Stage();
                VBox root = new VBox(b);
                root.getStyleClass().add("root");
                root.setStyle("-fx-font-size: " + px + "px; -fx-font-family: '" + font + "';");
                Scene scene = new Scene(root, app.unichat.Present.of(app.unichat.support.Numbers.doubleOf(System.getProperty("unichat.barWidth", "900"))), 200);
                scene.getStylesheets().add(CloakBarUiTest.class.getResource("/app/unichat/css/app.css").toExternalForm());
                stage.setScene(scene);
                stage.show();
                return b;
            });
            FxWait.settled();
            String shot = System.getProperty("unichat.barShot");
            if (shot != null) {
                var img = FxWait.fx(() -> bar.snapshot(null, null));
                ImageIO.write(SwingFXUtils.fromFXImage(img, null), "png", Path.of(shot + (int) px + ".png").toFile());
            }
            for (Node n : FxWait.fx(() -> List.copyOf(bar.lookupAll(".label")))) {
                Labeled l = (Labeled) n;
                if (!FxWait.fx(l::isVisible) || FxWait.fx(l::getText) == null || FxWait.fx(l::getText).isEmpty()) continue;
                Text drawn = (Text) FxWait.fx(() -> l.lookup(".text"));
                String full = FxWait.fx(l::getText);
                assertEquals(full.replace("\n", ""), FxWait.fx(drawn::getText).replace("\n", ""), "cut at " + px + "px in " + font);
            }
            // "55 %" lost the end of its "%" on a Mac at 160 %: it draws bold glyphs a little wider than JavaFX measures
            // them (headless measures and draws alike, so the cut doesn't show here). The number keeps room after it.
            javafx.scene.control.Label percent = FxWait.fx(() -> (javafx.scene.control.Label) bar.lookup(".upload-percent"));
            assertTrue(FxWait.fx(() -> percent.snappedRightInset() >= 0.15 * percent.getFont().getSize()), "room after the number at " + px + "px");
            FxWait.onFx(() -> bar.getScene().getWindow().hide());
        }
    }

    @Test
    void itsCrossCancelsThroughTheRoleAndItLetsGoOnceOutOfTheWindow() throws Exception {
        Fake job = new Fake();
        Stage[] stage = new Stage[1];
        CloakBar bar = FxWait.fx(() -> {
            CloakBar b = new CloakBar(job);
            stage[0] = new Stage();
            stage[0].setScene(new Scene(new VBox(b), 600, 200));
            stage[0].show();
            return b;
        });
        assertEquals(1, job.listeners.size(), "it listens while in a window");
        FxWait.onFx(() -> ((javafx.scene.control.Button) bar.lookupAll(".button").iterator().next()).fire());
        assertEquals(1, job.cancelled.get(), "the cross while protecting cancels");
        FxWait.onFx(stage[0]::close); // a window closed keeps its scene: the bar is still in it
        assertTrue(job.listeners.isEmpty(), "its window closed, it stops listening (the job is the app's: it held the window)");
        FxWait.onFx(stage[0]::show);
        assertEquals(1, job.listeners.size(), "shown again, it listens again");
        FxWait.onFx(stage[0]::close);
        FxWait.onFx(() -> ((VBox) bar.getParent()).getChildren().clear());
        assertTrue(job.listeners.isEmpty(), "out of the window, it stops listening");
    }

    /** A protection at 37 %, started a minute ago, that records what the bar asks. */
    private static final class Fake implements ImageProtection {
        final List<Runnable> listeners = new CopyOnWriteArrayList<>();
        final AtomicInteger cancelled = new AtomicInteger();
        final Protection status = new Protection(Protection.Phase.PROTECTING, "una foto de vacaciones.jpg", ProtectionLevel.MEDIUM,
                null, 0.37, System.currentTimeMillis() - 60_000, null);

        @Override public Protection status() { return status; }
        @Override public void addListener(Runnable l) { listeners.add(l); }
        @Override public void removeListener(Runnable l) { listeners.remove(l); }
        @Override public java.util.concurrent.CompletableFuture<@org.jspecify.annotations.Nullable Path> start(Path in, Path out, ProtectionLevel level) {
            return java.util.concurrent.CompletableFuture.completedFuture(null);
        }
        @Override public void cancel() { cancelled.incrementAndGet(); }
        @Override public void dismiss() { /* nothing finished */ }
        @Override public boolean canInstall() { return true; }
        @Override public boolean installed() { return true; }
        @Override public long downloadMb() { return 0; }
    }
}
