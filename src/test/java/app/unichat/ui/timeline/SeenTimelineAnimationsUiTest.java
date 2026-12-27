package app.unichat.ui.timeline;

import app.unichat.service.MockChatService;
import app.unichat.support.Seen;
import app.unichat.ui.FxWait;
import app.unichat.ui.Showing;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

/**
 * While nobody can see Unichat the timeline's counters rest: the AI's "writing… N s" (the upload bar's countdown is the
 * core's). They count again once it's seen.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class SeenTimelineAnimationsUiTest {
    private final List<Stage> stages = new ArrayList<>();
    private final List<Runnable> after = new ArrayList<>();

    @BeforeAll
    static void toolkit() throws Exception {
        CompletableFuture<Void> up = new CompletableFuture<>();
        try {
            Platform.startup(() -> up.complete(null));
        } catch (IllegalStateException running) {
            up.complete(null);
        }
        up.get();
        Platform.setImplicitExit(false);
    }

    @AfterEach
    void close() throws Exception {
        Seen.reset(true);
        after.forEach(Runnable::run);
        FxWait.onFx(() -> {
            stages.forEach(Stage::close);
            AiButtons.show(false);
        });
    }

    private void window(Parent root) throws InterruptedException {
        FxWait.onFx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(root, 700, 160));
            s.show();
            stages.add(s);
        });
    }

    /** Hides Unichat, then shows it again, checking {@code animating} each time. */
    private static void restsWhileUnseen(String what, java.util.concurrent.Callable<Boolean> animating) {
        FxWait.until(what + " counts while seen", animating);
        Seen.reset(false);
        FxWait.until(what + " rests while nobody can see it", () -> !animating.call());
        Seen.reset(true);
        FxWait.until(what + " counts again once seen", animating);
    }

    @Test
    void everyTimelineStopsWhenUnseenAndStartsWhenSeen() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        after.add(release::countDown);
        MockChatService svc = new MockChatService();
        Composer composer = FxWait.fx(() -> {
            AiButtons.show(true);
            Composer c = new Composer(svc, e -> { });
            c.setChat("!family:demo");
            return c;
        });
        window(composer);
        FxWait.onFx(() -> {
            ((TextArea) composer.lookup(".text-area")).setText("ola");
            app.unichat.service.WindowViews.ofItsOwn(svc).composing().useFixWriter(() -> p -> {
                try {
                    release.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return null;
            });
            ((Button) composer.lookup(".ai-fix-button")).fire();
        });
        restsWhileUnseen("the AI's working line", () -> composer.lookupAll(".ai-status").stream().anyMatch(Showing::animating));

        // The upload bar's countdown is the core's timer now (service/TasksTest.aRetryCountsDownEachSecond).
    }

    @Test
    void aTextWaitingToBeCorrectedHasAWheelThatRestsWhileUnseen() throws Exception {
        MockChatService svc = new MockChatService();
        app.unichat.service.compose.Composing core = app.unichat.service.WindowViews.ofItsOwn(svc).composing();
        core.correctNever(); // its correction never answers: it waits for good
        app.unichat.api.Writing writing = app.unichat.service.WindowViews.ofItsOwn(svc).composing().writing("seen");
        SendQueueView view = FxWait.fx(() -> new SendQueueView(writing, () -> "!family:demo"));
        writing.onChanged(view.onChange());
        after.add(() -> writing.onChanged(null));
        after.add(svc::stop);
        window(view);
        core.queue("!family:demo", "ola");
        restsWhileUnseen("the waiting text's wheel", () -> view.lookupAll(".message-fixing-wheel").stream()
                .anyMatch(n -> ((javafx.scene.control.ProgressIndicator) n).isIndeterminate()));
    }
}
