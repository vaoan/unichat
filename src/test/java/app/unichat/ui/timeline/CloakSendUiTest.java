package app.unichat.ui.timeline;

import app.unichat.api.Core;
import app.unichat.api.ImageProtection;
import app.unichat.api.Protection;
import app.unichat.api.ProtectionLevel;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Node;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "Protect a photo" asks the core's protection role whether it can start, and says why not. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class CloakSendUiTest {
    /** A protection that can or can't install, idle or busy. */
    private record Fake(boolean canInstall, boolean busy) implements ImageProtection {
        @Override public Protection status() {
            return busy ? new Protection(Protection.Phase.PROTECTING, "a.png", ProtectionLevel.LIGHT, null, 0.5, 1, null) : Protection.IDLE;
        }
        @Override public void addListener(Runnable l) { /* never changes */ }
        @Override public void removeListener(Runnable l) { /* never changes */ }
        @Override public java.util.concurrent.CompletableFuture<@org.jspecify.annotations.Nullable Path> start(Path in, Path out, ProtectionLevel level) {
            return java.util.concurrent.CompletableFuture.completedFuture(null);
        }
        @Override public void cancel() { /* nothing */ }
        @Override public void dismiss() { /* nothing */ }
        @Override public boolean installed() { return true; }
        @Override public long downloadMb() { return 0; }
    }

    private final List<String> toasts = new CopyOnWriteArrayList<>();
    private final List<Node> shown = new CopyOnWriteArrayList<>();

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

    private void open(ImageProtection p) throws InterruptedException {
        Core.use(p);
        CloakSend send = new CloakSend(app.unichat.service.WindowViews.ofItsOwn(new MockChatService()).composing().box("cloak"), shown::add, () -> { }, toasts::add);
        FxWait.onFx(() -> send.open("chat", () -> { }));
    }

    @Test
    void aComputerThatCantInstallTheToolIsToldSo() throws InterruptedException {
        open(new Fake(false, false));
        assertEquals(List.of(I18n.t("cloak.unsupported")), toasts);
        assertTrue(shown.isEmpty(), "no sheet");
    }

    @Test
    void aSecondPhotoWhileOneIsBeingProtectedIsToldToWait() throws InterruptedException {
        open(new Fake(true, true));
        assertEquals(List.of(I18n.t("cloak.busy")), toasts);
        assertTrue(shown.isEmpty(), "no sheet");
    }

    @Test
    void otherwiseTheLevelsSheetOpens() throws InterruptedException {
        open(new Fake(true, false));
        assertTrue(toasts.isEmpty(), "nothing to say");
        assertEquals(1, shown.size(), "the sheet with the levels");
    }
}
