package app.unichat.ui.chats;

import app.unichat.model.Network;
import app.unichat.service.OlderChats.Answer;
import app.unichat.service.OlderChats.Loading;
import app.unichat.service.OlderChats.Stage;
import app.unichat.service.TaskLines;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bar on top while older chats load, as the core says it (its moments are the core's: {@code service/TasksTest}):
 * the network, its stage and N of M, then each network's answer. A screen reader hears it all, and nothing is cut at
 * 160 % nor with a wide font.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class OlderChatsBarUiTest {
    private final List<javafx.stage.Stage> stages = new ArrayList<>();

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

    @AfterEach
    void close() throws InterruptedException {
        FxWait.onFx(() -> stages.forEach(javafx.stage.Stage::close));
    }

    private OlderChatsBar show(double px, String font) throws InterruptedException {
        OlderChatsBar bar = FxWait.fx(() -> {
            OlderChatsBar b = new OlderChatsBar();
            b.show(null);
            VBox root = new VBox(b);
            root.getStyleClass().add("root");
            root.setStyle("-fx-font-size: " + px + "px; -fx-font-family: '" + font + "';");
            Scene scene = new Scene(root, 900, 300);
            scene.getStylesheets().add(OlderChatsBarUiTest.class.getResource("/app/unichat/css/app.css").toExternalForm());
            javafx.stage.Stage stage = new javafx.stage.Stage();
            stage.setOpacity(0);
            stage.setScene(scene);
            stage.show();
            stages.add(stage);
            return b;
        });
        FxWait.settled();
        return bar;
    }

    private OlderChatsBar show() throws InterruptedException {
        return show(13, "System");
    }

    /** The core's line for {@code l}: its answers once it's done. */
    private static void set(OlderChatsBar bar, Loading l) throws InterruptedException {
        FxWait.onFx(() -> bar.show(TaskLines.olderChats(l, l.stage() == Stage.DONE)));
        FxWait.settled();
    }

    private static Loading at(Stage stage, int newChats) {
        return new Loading(Network.TELEGRAM, stage, newChats, 1, 3, Map.of());
    }

    @Test
    void showsTheNetworkTheStageAndNOfM() throws Exception {
        OlderChatsBar bar = show();
        assertFalse(FxWait.fx(bar::isVisible), "nothing running: no bar");
        set(bar, at(Stage.RESTARTING, 0));
        assertTrue(FxWait.fx(bar::isVisible));
        List<String> shown = FxWait.fx(() -> texts(bar));
        assertTrue(shown.contains(I18n.t("olderChats.bar.loading", "Telegram")), shown.toString());
        assertTrue(shown.contains(I18n.t("olderChats.bar.restarting")), shown.toString());
        assertTrue(shown.contains(I18n.t("olderChats.bar.count", 2, 3)), "the second of three networks: " + shown);
        set(bar, at(Stage.ASKING, 0));
        assertTrue(FxWait.fx(() -> texts(bar)).contains(I18n.t("olderChats.bar.asking")));
        set(bar, at(Stage.ARRIVING, 1));
        assertTrue(FxWait.fx(() -> texts(bar)).contains(I18n.n("olderChats.bar.arriving", 1)));
    }

    @Test
    void countsChatsArriving() throws Exception {
        OlderChatsBar bar = show();
        set(bar, at(Stage.ARRIVING, 37));
        assertTrue(FxWait.fx(() -> texts(bar)).contains("Llegando chats: 37 nuevos"), FxWait.fx(() -> texts(bar)).toString());
    }

    @Test
    void saysTheResult() throws Exception {
        OlderChatsBar bar = show();
        set(bar, at(Stage.ARRIVING, 30));
        Map<Network, Answer> answers = new LinkedHashMap<>();
        answers.put(Network.TELEGRAM, new Answer.Loaded(30));
        answers.put(Network.DISCORD, new Answer.Loaded(7));
        answers.put(Network.WHATSAPP, new Answer.NothingMore());
        set(bar, new Loading(Network.WHATSAPP, Stage.DONE, 0, 3, 3, answers));
        String said = String.join(" ", FxWait.fx(() -> texts(bar)));
        assertEquals("37 chats nuevos: Telegram 30, Discord 7. WhatsApp: nada más.", said);
        assertTrue(FxWait.fx(bar::isVisible), "said");
        FxWait.onFx(() -> bar.show(null));
        assertFalse(FxWait.fx(bar::isVisible), "the core says nothing more: it goes");
    }

    @Test
    void saysWhatWasNotPossible() throws Exception {
        OlderChatsBar bar = show();
        set(bar, at(Stage.RESTARTING, 0));
        String reason = I18n.t("olderChats.didntComeBack");
        set(bar, new Loading(Network.INSTAGRAM, Stage.DONE, 0, 1, 1, Map.of(Network.INSTAGRAM, new Answer.NotPossible(reason))));
        String said = String.join(" ", FxWait.fx(() -> texts(bar)));
        assertTrue(said.contains(I18n.t("olderChats.bar.notPossible", "Instagram", reason)), said);
        assertTrue(said.contains(I18n.t("olderChats.bar.noneNew")), said);
    }

    @Test
    void focusableWithItsWholeText() throws Exception {
        OlderChatsBar bar = show();
        set(bar, at(Stage.ARRIVING, 37));
        assertTrue(FxWait.fx(bar::isFocusTraversable), "reachable with Tab");
        String heard = FxWait.fx(bar::getAccessibleText);
        for (String line : FxWait.fx(() -> texts(bar))) assertTrue(heard.contains(line), "a screen reader hears " + line + ": " + heard);
    }

    @Test
    void nothingCutAt160PercentNorWithAWideFont() throws Exception {
        Map<Network, Answer> answers = new LinkedHashMap<>();
        answers.put(Network.TELEGRAM, new Answer.Loaded(300));
        answers.put(Network.GOOGLE_MESSAGES, new Answer.NothingMore());
        answers.put(Network.INSTAGRAM, new Answer.NotPossible(I18n.t("olderChats.didntComeBack")));
        for (String font : List.of("System", "Monospaced")) for (double px : List.of(13.0, 21.0)) {
            OlderChatsBar bar = show(px, font);
            set(bar, new Loading(Network.GOOGLE_MESSAGES, Stage.ARRIVING, 1234, 4, 5, Map.of()));
            cutNothing(bar, px + "px in " + font + ", running");
            set(bar, new Loading(Network.INSTAGRAM, Stage.DONE, 0, 5, 5, answers));
            cutNothing(bar, px + "px in " + font + ", done");
            FxWait.onFx(() -> bar.getScene().getWindow().hide());
        }
    }

    private static void cutNothing(OlderChatsBar bar, String where) throws InterruptedException {
        for (Node n : FxWait.fx(() -> List.copyOf(bar.lookupAll(".label")))) {
            Labeled l = (Labeled) n;
            String full = FxWait.fx(l::getText);
            if (!FxWait.fx(l::isVisible) || full == null || full.isEmpty()) continue;
            Text drawn = (Text) FxWait.fx(() -> l.lookup(".text"));
            assertEquals(full.replace("\n", ""), FxWait.fx(drawn::getText).replace("\n", ""), "cut at " + where);
        }
    }

    /** Every text shown in {@code n}. */
    private static List<String> texts(Node n) {
        List<String> out = new ArrayList<>();
        if (n instanceof Labeled l && l.isVisible() && l.getText() != null && !l.getText().isEmpty()) out.add(l.getText());
        if (n instanceof javafx.scene.Parent p) for (Node c : p.getChildrenUnmodifiable()) if (c.isVisible()) out.addAll(texts(c));
        return out;
    }
}
