package app.unichat.ui;

import app.unichat.Present;
import app.unichat.api.Bars;
import app.unichat.model.Network;
import app.unichat.service.ArchiveWaking;
import app.unichat.service.MockChatService;
import app.unichat.service.SendAs;
import app.unichat.service.TaskLines;
import app.unichat.service.UploadQueue;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Java window's task bars draw the core's lines ({@code Bars.tasks}), each on its own bar: a press is told to the
 * core, what the core refuses is said, and a file the window sends shows going up from the core's queue.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class TaskBarsUiTest {
    @TempDir Path dir;

    @Test
    void eachLineIsDrawnOnItsBarAndAPressIsToldToTheCore() throws Exception {
        TimelineWindow.toolkit();
        Told bars = new Told();
        List<String> opened = new CopyOnWriteArrayList<>();
        List<String> said = new CopyOnWriteArrayList<>();
        TaskBars tasks = FxWait.fx(() -> new TaskBars(bars, opened::add, said::add));
        Stage stage = FxWait.fx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(new VBox(tasks.bar(TaskLines.UPLOADS), tasks.bar(TaskLines.EXPLORING), tasks.bar(TaskLines.WAKING),
                    tasks.bar(TaskLines.PROTECTION), tasks.bar(TaskLines.OLDER_CHATS)), 800, 400));
            s.show();
            return s;
        });
        try {
            for (String id : List.of(TaskLines.UPLOADS, TaskLines.EXPLORING, TaskLines.WAKING, TaskLines.PROTECTION, TaskLines.OLDER_CHATS)) {
                assertFalse(FxWait.fx(() -> tasks.bar(id).isVisible()), id + ": the core says nothing of it yet");
            }
            Bars.TaskLine waking = Present.of(TaskLines.waking(new ArchiveWaking.Waking(ArchiveWaking.Step.CHATS, 2, 10), false));
            Bars.TaskLine exploring = new Bars.TaskLine(TaskLines.EXPLORING, "chat", null, "Revisando", "", "Familia", "Ir a Familia",
                    "!family:demo", "", "", "", 0.5, "Revisando Familia", List.of(new Bars.TaskAction("stop", "Detener", "Detener la búsqueda", true)));
            FxWait.onFx(() -> tasks.draw(List.of(exploring, waking)));
            assertTrue(FxWait.fx(() -> tasks.bar(TaskLines.WAKING).isVisible() && tasks.bar(TaskLines.EXPLORING).isVisible()));
            assertFalse(FxWait.fx(() -> tasks.bar(TaskLines.UPLOADS).isVisible()), "a bar the core says nothing of stays hidden");
            assertEquals(waking.a11y(), FxWait.fx(() -> tasks.bar(TaskLines.WAKING).getAccessibleText()));

            Button stop = FxWait.fx(() -> (Button) tasks.bar(TaskLines.EXPLORING).lookupAll(".button").stream()
                    .filter(n -> !(n instanceof Hyperlink)).findFirst().orElseThrow());
            FxWait.onFx(stop::fire);
            assertEquals(List.of("exploring/stop"), bars.acted, "the press is told to the core");
            FxWait.onFx(() -> ((Hyperlink) Present.of(tasks.bar(TaskLines.EXPLORING).lookup(".upload-where"))).fire());
            assertEquals(List.of("!family:demo"), opened, "its chat opens through the core");

            bars.refusal = "Ese botón ya no está";
            FxWait.onFx(stop::fire);
            FxWait.until("the refusal is said", () -> said.contains("Ese botón ya no está"));

            FxWait.onFx(() -> tasks.draw(List.of(waking)));
            assertFalse(FxWait.fx(() -> tasks.bar(TaskLines.EXPLORING).isVisible()), "a line gone hides its bar");
        } finally {
            FxWait.onFx(stage::close);
        }
    }

    @Test
    void aFileInTheCoresQueueShowsGoingUpInTheWindow() throws Exception {
        CompletableFuture<Void> going = new CompletableFuture<>();
        MockChatService svc = new MockChatService() {
            @Override
            public CompletableFuture<Void> sendQueuedFile(String chatId, Path file, @Nullable String replyToId, SendAs as, DoubleConsumer progress) {
                return going;
            }
        };
        String name = "nota-" + java.util.UUID.randomUUID() + ".txt";
        Path file = Files.writeString(dir.resolve(name), "hola");
        TimelineWindow.toolkit();
        Stage stage = FxWait.fx(Stage::new);
        MainView view = FxWait.fx(() -> {
            MainView v = new MainView(svc, stage, () -> { }, url -> { });
            stage.setOpacity(0);
            stage.setScene(new Scene(v, 1000, 700));
            stage.show();
            return v;
        });
        try {
            // The window's files go through its box into the core's queue (FileSendings has no role of its own): the bar draws that.
            app.unichat.service.FileSendings.of(svc)
                    .addAll(List.of(new UploadQueue.Upload("!family:demo", file, null, SendAs.DOCUMENT)));
            FxWait.until("the upload bar shows the file", () -> view.lookupAll(".upload-bar").stream().anyMatch(b -> b.isVisible()
                    && b.lookupAll(".label").stream().anyMatch(l -> name.equals(((javafx.scene.control.Labeled) l).getText()))));
        } finally {
            UploadQueue.of(svc).cancel();
            going.complete(null);
            FxWait.onFx(() -> {
                view.dispose();
                stage.close();
            });
            UploadQueue.forget(svc);
            svc.stop();
        }
    }

    /** Bars that record what's pressed, and refuse it when told to. */
    private static final class Told implements Bars {
        final List<String> acted = new CopyOnWriteArrayList<>();
        volatile @Nullable String refusal;

        @Override public @Nullable Banner banner() { return null; }
        @Override public @Nullable UpdateLine update() { return null; }
        @Override public List<AccountAlert> alerts() { return List.of(); }
        @Override public List<TaskLine> tasks() { return List.of(); }

        @Override
        public CompletableFuture<Void> actOnTask(String taskId, String actionId) {
            String no = refusal;
            if (no != null) return CompletableFuture.failedFuture(new IllegalStateException(no));
            acted.add(taskId + "/" + actionId);
            return CompletableFuture.completedFuture(null);
        }

        @Override public void dismissUpdate() { /* none shown */ }
        @Override public void fixAlert(Network n) { /* none shown */ }
        @Override public void dismissAlert(Network n) { /* none shown */ }
        @Override public void onChanged(@Nullable Runnable listener) { /* the test draws */ }
        @Override public void onToast(@Nullable Consumer<Toast> listener) { /* none said */ }
    }
}
