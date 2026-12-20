package app.unichat.ui;

import app.unichat.api.AppUpdates;
import app.unichat.api.Release;
import app.unichat.api.UpdateCheck;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The update bar knows the update check only through {@link AppUpdates}: what it says pending shows, its cross dismisses. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class UpdateBarUiTest {
    /** An update check that holds one release and records what the bar asks. */
    private static final class Fake implements AppUpdates {
        final List<Consumer<@Nullable Release>> listeners = new CopyOnWriteArrayList<>();
        final List<Release> dismissed = new CopyOnWriteArrayList<>();
        volatile @Nullable Release pending = new Release("v1.5.0", "https://example.invalid/1.5.0");

        @Override public @Nullable Release pending() { return pending; }
        @Override public void dismiss(Release r) {
            dismissed.add(r);
            pending = null;
            listeners.forEach(l -> l.accept(null));
        }
        @Override public CompletableFuture<UpdateCheck> checkNow() { return CompletableFuture.completedFuture(new UpdateCheck(UpdateCheck.Outcome.UP_TO_DATE, null)); }
        @Override public void settingChanged() { /* nothing to look at */ }
        @Override public void addListener(Consumer<@Nullable Release> l) { listeners.add(l); }
        @Override public void removeListener(Consumer<@Nullable Release> l) { listeners.remove(l); }
    }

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
    void aPendingReleaseShowsAndItsCrossDismissesItThroughTheRole() throws Exception {
        Fake updates = new Fake();
        String[] opened = new String[1];
        Stage[] stage = new Stage[1];
        UpdateBar bar = FxWait.fx(() -> {
            UpdateBar b = new UpdateBar(updates, u -> opened[0] = u);
            stage[0] = new Stage();
            stage[0].setOpacity(0);
            stage[0].setScene(new Scene(b, 500, 120));
            stage[0].show();
            return b;
        });
        try {
            assertTrue(FxWait.fx(bar::isVisible), "a pending release shows");
            assertTrue(FxWait.fx(() -> bar.lookupAll(".label").stream().anyMatch(n -> ((Label) n).getText().contains("1.5.0"))),
                    "it names the version as people read it");
            assertEquals(1, updates.listeners.size(), "it listens for changes");
            List<Node> buttons = FxWait.fx(() -> List.copyOf(bar.lookupAll(".button")));
            FxWait.onFx(() -> ((Button) buttons.getFirst()).fire());
            assertEquals("https://example.invalid/1.5.0", opened[0], "download opens the release's page");
            FxWait.onFx(() -> ((Button) buttons.getLast()).fire());
            assertEquals(List.of(new Release("v1.5.0", "https://example.invalid/1.5.0")), updates.dismissed);
            FxWait.until("the bar hides once nothing is pending", () -> !bar.isVisible());
            FxWait.onFx(bar::dispose);
            assertTrue(updates.listeners.isEmpty(), "disposing stops listening");
            assertFalse(FxWait.fx(bar::isVisible));
        } finally {
            FxWait.onFx(() -> stage[0].close());
        }
    }
}
