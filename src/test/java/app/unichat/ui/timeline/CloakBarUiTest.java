package app.unichat.ui.timeline;

import app.unichat.service.TaskLines;
import app.unichat.ui.FxWait;
import app.unichat.ui.TaskBar;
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
        // Linux's fonts are wider than the Mac's: "falta menos de un minuto" lost its end there, in CI only. A wide font
        // here shows it on any system.
        for (String font : List.of("System", "Monospaced")) for (double px : List.of(13.0, 21.0)) {
            CloakBar bar = FxWait.fx(() -> {
                CloakBar b = new CloakBar();
                b.show(TaskLines.protection(PROTECTING, System.currentTimeMillis()));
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
    void itsCrossCancelsThroughTheCore() throws Exception {
        List<String> pressed = new CopyOnWriteArrayList<>();
        Stage[] stage = new Stage[1];
        CloakBar bar = FxWait.fx(() -> {
            CloakBar b = new CloakBar();
            b.use(new TaskBar.Hands((task, action) -> pressed.add(task + "/" + action), chat -> { }));
            b.show(TaskLines.protection(PROTECTING, System.currentTimeMillis()));
            stage[0] = new Stage();
            stage[0].setScene(new Scene(new VBox(b), 600, 200));
            stage[0].show();
            return b;
        });
        javafx.scene.control.Button cross = FxWait.fx(() -> (javafx.scene.control.Button) bar.lookupAll(".button").iterator().next());
        assertEquals(app.unichat.support.I18n.t("cloak.bar.cancel"), FxWait.fx(cross::getAccessibleText));
        FxWait.onFx(cross::fire);
        assertEquals(List.of("protection/cancel"), pressed, "the cross while protecting cancels, through the core");
        FxWait.onFx(cross::requestFocus);
        Protection further = new Protection(Protection.Phase.PROTECTING, PROTECTING.file(), PROTECTING.level(), null, 0.6,
                PROTECTING.startedMs(), null);
        FxWait.onFx(() -> bar.show(TaskLines.protection(further, System.currentTimeMillis()))); // the core's next line, further on
        FxWait.settled();
        assertTrue(FxWait.fx(() -> bar.getScene().getFocusOwner() == cross), "drawn again, the focus stays on the cross");
        FxWait.onFx(stage[0]::close);
    }

    /** A protection at 37 %, started a minute ago. */
    private static final Protection PROTECTING = new Protection(Protection.Phase.PROTECTING, "una foto de vacaciones.jpg",
            ProtectionLevel.MEDIUM, null, 0.37, System.currentTimeMillis() - 60_000, null);
}
