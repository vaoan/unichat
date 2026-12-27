package app.unichat.service;

import app.unichat.api.Bars;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The toasts the core says: to one window or to all, each for the time the core gives. */
class ToastsTest {
    @TempDir Path dir;

    private static WindowViews views(MockChatService svc) {
        return WindowViews.start(svc, WindowStates.inMemory(), new ManualLater(), Clock.system(ZoneId.systemDefault()));
    }

    /** The texts of the toasts {@code window} hears. */
    private static List<String> heard(WindowViews views, String window) {
        List<String> heard = new CopyOnWriteArrayList<>();
        views.bars(window).onToast(t -> heard.add(t.text()));
        return heard;
    }

    @Test
    void aToastGoesToItsWindowOnly() {
        MockChatService svc = new MockChatService();
        try {
            WindowViews views = views(svc);
            List<String> one = heard(views, "one");
            List<String> two = heard(views, "two");
            views.toasts().tell("one", "hola");
            assertEquals(List.of("hola"), one);
            assertEquals(List.of(), two);
            views.bars("one").onToast(null);
            views.toasts().tell("one", "otra");
            assertEquals(List.of("hola"), one, "a window that stopped listening hears nothing more");
            views.toasts().tellAll("todos");
            assertEquals(List.of("todos"), two);
        } finally {
            WindowViews.forget(svc);
            svc.stop();
        }
    }

    @Test
    void aLongToastStaysLongerAndLongerStillWithReducedMotion() {
        MockChatService svc = new MockChatService();
        try {
            WindowViews views = views(svc);
            List<Bars.Toast> heard = new CopyOnWriteArrayList<>();
            views.bars("one").onToast(heard::add);
            views.toasts().tell("one", "short");
            views.toasts().tellLong("one", "long");
            views.toasts().tellLong("two", "nobody");
            assertEquals(List.of(new Bars.Toast("short", 3000, 5000), new Bars.Toast("long", 8000, 12_000)), heard);
        } finally {
            WindowViews.forget(svc);
            svc.stop();
        }
    }

    @Test
    void thePreferencesWarningComesFirstToEachNewListener() {
        MockChatService svc = new MockChatService() {
            @Override public @Nullable String preferencesWarning() { return "x"; }
        };
        try {
            WindowViews views = views(svc);
            assertEquals(List.of("x"), heard(views, "one"));
            assertEquals(List.of("x"), heard(views, "two"), "every window hears it");
            assertEquals(List.of("x"), heard(views, "one"), "and a view built again in the same window");
        } finally {
            WindowViews.forget(svc);
            svc.stop();
        }
    }

    @Test
    @SuppressFBWarnings(value = "OVERLY_PERMISSIVE_FILE_PERMISSION", justification = "the test opens a folder's permissions again after taking them away")
    void aSaveFailureReachesEveryWindow() throws Exception {
        assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"));
        MockChatService svc = new MockChatService(new PreferencesFile(dir.resolve("preferences.json"), dir.resolve("server-seen.json")));
        try {
            WindowViews views = views(svc);
            CompletableFuture<String> one = new CompletableFuture<>();
            CompletableFuture<String> two = new CompletableFuture<>();
            views.bars("one").onToast(t -> one.complete(t.text()));
            views.bars("two").onToast(t -> two.complete(t.text()));
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("r-xr-xr-x"));
            assumeTrue(!Files.isWritable(dir));
            svc.createFolder("Trabajo");
            assertEquals(I18n.t("folders.saveFailed"), one.get(), "told on the saving's own thread");
            assertEquals(I18n.t("folders.saveFailed"), two.get());
        } finally {
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwxr-xr-x"));
            WindowViews.forget(svc);
            svc.stop();
        }
    }

    @Test
    void aToastLastsThreeSecondsOrFiveWithReducedMotion() {
        MockChatService svc = new MockChatService();
        try {
            WindowViews views = views(svc);
            List<Bars.Toast> heard = new CopyOnWriteArrayList<>();
            views.bars("one").onToast(heard::add);
            views.toasts().tell("one", "hola");
            assertEquals(List.of(new Bars.Toast("hola", 3000, 5000)), heard);
        } finally {
            WindowViews.forget(svc);
            svc.stop();
        }
    }
}
