package app.unichat.ui.timeline;

import app.unichat.api.Timeline;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.ui.FxWait;
import app.unichat.ui.NoTimeline;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** What the window says when the core can't do what was asked, and what it draws when the core has nothing to say. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class TimelineFailuresUiTest {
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
    void aPinThatCantBeFoundIsSaidAndNothingIsShown() throws Exception {
        List<String> toasts = new CopyOnWriteArrayList<>();
        List<String> revealed = new CopyOnWriteArrayList<>();
        CompletableFuture<String> notThere = CompletableFuture.failedFuture(new IllegalStateException("No está ya en el chat"));
        Timeline t = NoTimeline.with(Map.of(
                "pins", a -> new Timeline.PinsView("Fijado", "", "Ana: hola", "Ir al fijado", "Quitar"),
                "goToPin", a -> notThere));
        PinnedBar bar = FxWait.fx(() -> new PinnedBar(t, revealed::add, toasts::add));
        FxWait.onFx(() -> {
            bar.show("!c");
            ((Button) bar.node().lookup(".pinned-go")).fire();
        });
        FxWait.until("the core's reason is said", () -> toasts.contains("No está ya en el chat"));
        assertEquals(List.of(), revealed, "nothing to go to");
    }

    @Test
    void aChatTheCoreNoLongerHasShowsItsOwnNameNotTheOneBefore() throws Exception {
        Chat before = new Chat("!a");
        before.setTitle("Antes");
        before.setNetwork(Network.DISCORD);
        Chat gone = new Chat("!b");
        gone.setTitle("Después");
        gone.setNetwork(Network.WHATSAPP);
        Timeline t = NoTimeline.with(Map.of("header", a -> "!a".equals(a[0])
                ? new Timeline.Header("Antes", "Discord", "Discord", "!s", "Servidor ›", "Ver canales") : null));
        app.unichat.service.MockChatService svc = new app.unichat.service.MockChatService();
        try {
            HBox row = FxWait.fx(() -> {
                ThreadTitle title = new ThreadTitle(svc, t);
                HBox r = title.row(new HBox(), () -> { }, id -> { });
                title.show(before);
                title.show(gone);
                return r;
            });
            assertEquals("Después", FxWait.fx(() -> ((Label) row.lookup(".thread-title")).getText()));
            assertEquals("", FxWait.fx(() -> ((Label) row.lookup(".thread-subtitle")).getText()), "nothing of the chat before");
            assertFalse(FxWait.fx(() -> row.lookup(".thread-server").isVisible()), "nor its server: " + ((Hyperlink) row.lookup(".thread-server")).getText());
        } finally {
            svc.stop();
        }
    }
}
