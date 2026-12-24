package app.unichat.service.pages;

import app.unichat.api.AppUpdates;
import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.api.UpdateCheck;
import app.unichat.service.FakeUpdates;
import app.unichat.support.AppVersion;
import app.unichat.support.ErrorReport;
import app.unichat.support.I18n;
import app.unichat.support.Opening;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Acerca de, as the core draws it for any window. */
class AboutPageTest {
    @TempDir
    Path dir;
    private final Preferences before = Core.preferences();
    private final AppUpdates updatesBefore = Core.updates();
    private final Opening.Opener openerBefore = Opening.opener();
    private final FakeUpdates updates = new FakeUpdates();
    private final Semaphore told = new Semaphore(0);
    private final AboutPage page = new AboutPage();

    @BeforeEach
    void fakes() {
        Core.use(new MemoryPreferences(dir));
        Core.use(updates);
    }

    @AfterEach
    void back() {
        Core.use(before);
        Core.use(updatesBefore);
        Opening.openWith(openerBefore);
    }

    private String checked(UpdateCheck outcome) throws InterruptedException, java.util.concurrent.ExecutionException {
        CompletableFuture<UpdateCheck> answer = new CompletableFuture<>();
        updates.answer(answer);
        Context c = Contexts.telling(told::release);
        page.draw(c).press("about.check", "").get();
        told.acquire();
        assertEquals(I18n.t("settings.about.checking"), page.draw(c).item("about.status").label());
        answer.complete(outcome);
        told.acquire();
        return page.draw(c).item("about.status").label();
    }

    @Test
    void aCheckSaysEachOutcome() throws Exception {
        assertEquals(I18n.t("settings.about.upToDate", AppVersion.current()), checked(new UpdateCheck(UpdateCheck.Outcome.UP_TO_DATE, null)));
        assertFalse(page.draw(Contexts.plain()).has("about.download"));
        assertEquals(I18n.t("settings.about.checkFailed"), checked(new UpdateCheck(UpdateCheck.Outcome.FAILED, null)));
        assertEquals(I18n.t("update.available", FakeUpdates.RELEASE.shown()),
                checked(new UpdateCheck(UpdateCheck.Outcome.NEWER, FakeUpdates.RELEASE)));
        var link = page.draw(Contexts.plain()).item("about.download");
        assertEquals(Kind.LINK, link.kind());
        assertEquals(FakeUpdates.RELEASE.url(), link.detail());
    }

    @Test
    void theReportGoesToTheClipboard() throws Exception {
        Path logs = Core.preferences().dir().resolve("logs");
        Path log = logs.resolve("unichat.log");
        Files.createDirectories(logs);
        Files.writeString(log, "2026-12-23 10:00:00 WARN something went wrong\n");
        Context c = Contexts.telling(told::release);
        String report = page.draw(c).press("about.copyReport", "").get();
        assertEquals(ErrorReport.of(log), report);
        told.acquire();
        assertEquals(I18n.t("settings.about.copied"), page.draw(c).item("about.copyReport").label());
    }

    @Test
    void openingTheLogsFolderThatFailsSaysSo() throws Exception {
        CompletableFuture<Path> asked = new CompletableFuture<>();
        Opening.openWith(p -> {
            asked.complete(p);
            throw new IOException("no file manager");
        });
        Context c = Contexts.telling(told::release);
        assertEquals(I18n.t("settings.about.openLogs"), page.draw(c).item("about.openLogs").label());
        page.draw(c).press("about.openLogs", "").get();
        assertEquals(Core.preferences().dir().resolve("logs"), asked.get());
        told.acquire();
        assertEquals(I18n.t("settings.about.openLogsFailed"), page.draw(c).item("about.openLogs").label());
        assertTrue(Files.isDirectory(asked.get()), "made before it's opened");
    }
}
